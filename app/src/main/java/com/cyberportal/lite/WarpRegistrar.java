package com.cyberportal.lite;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;

/**
 * Локальная регистрация бесплатного WARP-ключа + офлайн-шаблон AmneziaWG.
 *
 * Генерируем X25519-пару (чистый BigInteger, без внешних библиотек),
 * пробуем зарегистрировать публичный ключ в Cloudflare API. Если API
 * недоступен (в РФ часто режут api.cloudflareclient.com) — собираем конфиг
 * из встроенного шаблона AmneziaWG: там уже есть валидный WARP-ключ и
 * обфускация (S1..I5), поэтому такой «локальный» WARP реально поднимается
 * и живёт дольше обычного WireGuard за счёт обхода DPI.
 */
public final class WarpRegistrar {

    /** Пары версия API / CF-Client-Version: старые версии живут дольше новых. */
    private static final String[][] API_URLS = {
            {"https://api.cloudflareclient.com/v0a2158/reg", "a-6.11-2223"},
            {"https://api.cloudflareclient.com/v0a1922/reg", "a-6.3-1922"},
            {"https://api.cloudflareclient.com/v0a5641/reg", "a-6.38.9-5641"}
    };
    private static final String UA = "okhttp/3.12.1";

    /** Публичный ключ WARP-пира Cloudflare. */
    public static final String WARP_PEER_KEY = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=";
    public static final String DEFAULT_ENDPOINT_HOST = "engage.cloudflareclient.com";

    /** anycast-адреса Cloudflare WARP: разные «узлы» для профилей по странам. */
    public static final String[] ANYCAST_HOSTS = {
            "162.159.192.1", "162.159.192.2", "162.159.193.1", "162.159.195.1",
            "188.114.96.1", "188.114.97.1", "188.114.98.1", "188.114.99.1"
    };

    /** Curve25519: p = 2^255 - 19, a24 = 121665. */
    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger A24 = BigInteger.valueOf(121665);
    private static final BigInteger ZERO = BigInteger.ZERO;
    private static final BigInteger ONE = BigInteger.ONE;
    private static final BigInteger TWO = BigInteger.valueOf(2);

    private WarpRegistrar() {
    }

    public static final int DEFAULT_MTU = 1280;
    /** 500 — рабочий порт Cloudflare у большинства провайдеров; 2408 часто режут. */
    public static final int DEFAULT_PORT = 500;
    public static final int DEFAULT_KEEPALIVE = 25;
    public static final String DEFAULT_DNS = "1.1.1.1, 1.0.0.1";

    public static final int[] MTU_POOL = {1280, 1360, 1420};

    /**
     * Настройки DPI-маскировки AmneziaWG. Параметры читаются из prefs UI и
     * передаются и в генератор, и в переупаковщик импортированных конфигов —
     * так состав обманок одинаков для любого WARP-конфига.
     */
    public static final class MaskOpts {
        public int jc = 6;
        public int jmin = 50;
        public int jmax = 400;
        public int jitter = 20;
        public int decoys = 5;
        public boolean fakeQuic = true;
        public boolean fakeTls = true;
        public boolean fakeDns = true;
        /** IKEv2/IPsec (UDP/500) — родной протокол для порта WARP; DPI видит VPN-шум. */
        public boolean fakeIke = true;
        /** STUN (WebRTC/голосовые звонки) — UDP, который провайдеры почти не трогают. */
        public boolean fakeStun = true;
        /** DTLS ClientHello (медиа-трафик WebRTC/SRTP). */
        public boolean fakeDtls = false;
        /** NTP-запрос (UDP/123) — крошечный пакет, который режут в последнюю очередь. */
        public boolean fakeNtp = false;
        public boolean aggressive = false;
        public boolean mtuAuto = false;
        /** перебирать anycast-IP Cloudflare, если конкретный адрес заблокирован */
        public boolean rotateHost = true;
        /** антибан: мешать порядок обманок между коннектами — первая всегда одна
         *  и та же = устойчивый фингерпринт для DPI. */
        public boolean shuffleDecoys = true;
        /** антибан: подставлять в TLS-обманку живой SNI из пула популярных хостов. */
        public boolean randomSni = true;

        public static MaskOpts fromPrefs(SharedPreferences sp) {
            MaskOpts o = new MaskOpts();
            if (sp == null) return o;
            o.jc = clamp(sp.getInt("warp_jc", 6), 1, 64);
            o.jmin = clamp(sp.getInt("warp_jmin", 50), 1, 1200);
            o.jmax = clamp(sp.getInt("warp_jmax", 400), o.jmin + 10, 1500);
            o.jitter = clamp(sp.getInt("warp_jitter", 20), 0, 100);
            o.decoys = clamp(sp.getInt("warp_decoys", 5), 2, 5);
            o.fakeQuic = sp.getBoolean("warp_fq", true);
            o.fakeTls = sp.getBoolean("warp_ft", true);
            o.fakeDns = sp.getBoolean("warp_fd", true);
            o.fakeIke = sp.getBoolean("warp_fike", true);
            o.fakeStun = sp.getBoolean("warp_fstun", true);
            o.fakeDtls = sp.getBoolean("warp_fdtls", false);
            o.fakeNtp = sp.getBoolean("warp_fntp", false);
            o.aggressive = sp.getBoolean("warp_aggr", false);
            o.mtuAuto = sp.getBoolean("warp_mtuauto", false);
            o.rotateHost = sp.getBoolean("warp_rhost", true);
            o.shuffleDecoys = sp.getBoolean("warp_shuf", true);
            o.randomSni = sp.getBoolean("warp_sni", true);
            return o;
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** base ± base*pct/100, зажатое в [lo, hi]. */
    private static int spread(int baseVal, int pct, int lo, int hi) {
        int span = baseVal * pct / 100;
        int v = span <= 0 ? baseVal : baseVal - span + RNG.nextInt(span * 2 + 1);
        return clamp(v, lo, hi);
    }

    public static String register() throws Exception {
        return register(DEFAULT_MTU, DEFAULT_PORT, DEFAULT_DNS, DEFAULT_KEEPALIVE, null, false);
    }

    public static String register(int mtu, int port, String dns) throws Exception {
        return register(mtu, port, dns, DEFAULT_KEEPALIVE, null, false);
    }

    /**
     * @param mtu        MTU интерфейса (1280 безопасный, 1360/1420 быстрее)
     * @param port       порт peer'а (WARP: 2408/500/1701/4500)
     * @param dns        список DNS через запятую
     * @param keepalive  PersistentKeepalive (0 — выкл, 15/25/50)
     * @param template   встроенный AmneziaWG-шаблон (fallback, может быть null)
     * @param masking    добавить маскировочные пакеты (Jc/Jmin/Jmax/I1..I5) из шаблона
     * @return готовый INI-конфиг
     */
    public static String register(int mtu, int port, String dns, int keepalive,
                                  String template, boolean masking) throws Exception {
        return register(mtu, port, dns, keepalive, template, masking, null);
    }

    public static String register(int mtu, int port, String dns, int keepalive,
                                  String template, boolean masking, MaskOpts opts) throws Exception {
        return register(mtu, port, dns, keepalive, template, masking, opts, null);
    }

    public static String register(int mtu, int port, String dns, int keepalive,
                                  String template, boolean masking, MaskOpts opts,
                                  android.content.SharedPreferences sp) throws Exception {
        MaskOpts o = opts == null ? new MaskOpts() : opts;
        int safeMtu = mtu >= 576 && mtu <= 9000 ? mtu : DEFAULT_MTU;
        if (o.mtuAuto) safeMtu = MTU_POOL[RNG.nextInt(MTU_POOL.length)];
        int safePort = port > 0 && port < 65536 ? port : DEFAULT_PORT;
        int safeKa = keepalive < 0 ? DEFAULT_KEEPALIVE : Math.min(keepalive, 3600);
        // keepalive ±5 с: ровные 25 с у всех — узнаваемый ритм, серверу разница не важна
        if (safeKa > 0) safeKa = clamp(safeKa + RNG.nextInt(11) - 5, 10, 3600);
        String safeDns = dns == null || dns.trim().isEmpty() ? DEFAULT_DNS : dns.trim();

        String priv = "";
        String address = "";
        String peerKey = WARP_PEER_KEY;
        String reserved = "";
        String endpointHost = DEFAULT_ENDPOINT_HOST;
        boolean cloud = false;

        // --- backoff: если подряд несколько неудач — не долбимся в API,
        // сразу идём в офлайн-шаблон, экономим время и трафик пользователя.
        boolean useCloud = true;
        if (sp != null) {
            int fails = sp.getInt("warp_reg_fail_count", 0);
            long lastFail = sp.getLong("warp_reg_last_fail_time", 0);
            long since = System.currentTimeMillis() - lastFail;
            // сутки без попыток — сеть/DPI могли измениться, начинаем заново
            if (lastFail > 0 && since > 24L * 3600L * 1000L) {
                fails = 0;
                sp.edit().putInt("warp_reg_fail_count", 0).apply();
            }
            if (fails >= 3) {
                // backoff 30с, 60с, 90с… но не больше 10 минут: иначе после
                // серии неудач живую сеть так и не проверим
                long backoffMs = Math.min(30000L * fails, 600000L);
                if (since < backoffMs) {
                    useCloud = false;
                }
            }
        }

        CloudResult cr = null;
        if (useCloud) {
            try {
                cr = tryCloudflare(safeMtu);
            } catch (Throwable ignore) {
            }
        }
        if (cr != null) {
            priv = cr.privateKey;
            address = cr.address;
            peerKey = cr.peerKey;
            reserved = cr.reserved;
            endpointHost = cr.endpointHost;
            cloud = true;
            // успех — сбрасываем счётчик неудач
            if (sp != null) {
                sp.edit().putInt("warp_reg_fail_count", 0).apply();
            }
        } else if (useCloud && sp != null) {
            // неудача — увеличиваем счётчик и фиксируем время
            int fails = Math.min(sp.getInt("warp_reg_fail_count", 0) + 1, 1000);
            sp.edit()
                    .putInt("warp_reg_fail_count", fails)
                    .putLong("warp_reg_last_fail_time", System.currentTimeMillis())
                    .apply();
        }

        // офлайн-шаблон: берём его ключ/адрес/пира, если регистрация не прошла
        String tpl = template == null ? "" : template;
        if (!cloud) {
            String tp = field(tpl, "PrivateKey");
            String ta = field(tpl, "Address");
            String tk = field(tpl, "PublicKey");
            String tr = field(tpl, "Reserved");
            if (!tp.isEmpty()) priv = tp;
            if (!ta.isEmpty()) address = ta;
            if (!tk.isEmpty()) peerKey = tk;
            if (!tr.isEmpty()) reserved = tr;
            String ep = field(tpl, "Endpoint");
            if (!ep.isEmpty()) endpointHost = hostOnly(ep);
            if (priv.isEmpty()) {
                throw new IllegalStateException("cloudflare недоступен, а шаблон без PrivateKey");
            }
        }

        List<String> awg = buildAwg(masking, o);

        StringBuilder sb = new StringBuilder();
        sb.append("[Interface]\n");
        sb.append("PrivateKey = ").append(priv).append('\n');
        if (!address.isEmpty()) sb.append("Address = ").append(address).append('\n');
        sb.append("DNS = ").append(safeDns).append('\n');
        sb.append("MTU = ").append(safeMtu).append('\n');
        for (String line : awg) sb.append(line).append('\n');
        sb.append('\n');
        sb.append("[Peer]\n");
        sb.append("PublicKey = ").append(peerKey).append('\n');
        sb.append("AllowedIPs = 0.0.0.0/0, ::/0\n");
        sb.append("Endpoint = ").append(endpointHost).append(':').append(safePort).append('\n');
        if (safeKa > 0) sb.append("PersistentKeepalive = ").append(safeKa).append('\n');
        if (!reserved.isEmpty()) sb.append("Reserved = ").append(reserved).append('\n');
        return sb.toString();
    }

    /** Итог удачной регистрации в Cloudflare. */
    private static final class CloudResult {
        String privateKey = "";
        String address = "";
        String peerKey = WARP_PEER_KEY;
        String reserved = "";
        String endpointHost = DEFAULT_ENDPOINT_HOST;
    }

    private static CloudResult tryCloudflare(int mtu) throws Exception {
        SecureRandom rnd = new SecureRandom();
        byte[] privBytes = new byte[32];
        rnd.nextBytes(privBytes);
        byte[] base = new byte[32];
        base[0] = 9;
        byte[] pub = x25519(privBytes, base);

        JSONObject body = new JSONObject()
                .put("key", b64(pub))
                .put("fcm_token", "")
                .put("install_id", "")
                .put("locale", "en_US")
                .put("model", "PC")
                .put("tos", nowRfc3339())
                .put("type", "Android");

        JSONObject root = null;
        Exception last = null;
        for (String[] api : API_URLS) {
            try {
                root = new JSONObject(post(api[0], api[1], body.toString()));
                if (root.optBoolean("success", false)) break;
                last = new IllegalStateException("cloudflare: " + root.optJSONArray("errors"));
                root = null;
            } catch (Exception e) {
                last = e;
                root = null;
            }
        }
        if (root == null) {
            throw last == null ? new IllegalStateException("cloudflare недоступен") : last;
        }

        CloudResult r = new CloudResult();
        r.privateKey = b64(privBytes);

        JSONObject result = root.getJSONObject("result");
        JSONObject config = result.optJSONObject("config");
        if (config == null) config = result;

        JSONObject iface = config.optJSONObject("interface");
        JSONObject addrs = iface == null ? null : iface.optJSONObject("addresses");
        String v4 = addrs == null ? "" : addrs.optString("v4", "");
        String v6 = addrs == null ? "" : addrs.optString("v6", "");
        StringBuilder addr = new StringBuilder();
        if (!v4.isEmpty()) addr.append(v4).append("/32");
        if (!v6.isEmpty()) {
            if (addr.length() > 0) addr.append(", ");
            addr.append(v6).append("/128");
        }
        r.address = addr.toString();

        JSONArray peers = config.optJSONArray("peers");
        JSONObject peer = peers != null && peers.length() > 0 ? peers.getJSONObject(0) : null;
        if (peer != null) {
            String pk = peer.optString("public_key", "");
            if (!pk.isEmpty()) r.peerKey = pk;
            JSONObject ep = peer.optJSONObject("endpoint");
            if (ep != null) {
                String ev4 = ep.optString("v4", "");
                String host = ep.optString("host", "");
                if (!ev4.isEmpty()) r.endpointHost = hostOnly(ev4);
                else if (!host.isEmpty()) r.endpointHost = hostOnly(host);
            }
        }

        String clientId = config.optString("client_id", "");
        if (clientId.isEmpty()) clientId = result.optString("client_id", "");
        if (!clientId.isEmpty()) {
            try {
                byte[] cid = Base64.getDecoder().decode(clientId);
                if (cid.length >= 3) {
                    r.reserved = (cid[0] & 0xFF) + ", " + (cid[1] & 0xFF) + ", " + (cid[2] & 0xFF);
                }
            } catch (Throwable ignored) {
            }
        }
        if (r.endpointHost.isEmpty()) r.endpointHost = DEFAULT_ENDPOINT_HOST;
        if (r.privateKey.isEmpty() || r.address.isEmpty()) {
            throw new IllegalStateException("cloudflare вернул пустой конфиг");
        }
        return r;
    }

    // ------------------------------------------------------------ AmneziaWG

    private static final SecureRandom RNG = new SecureRandom();

    /**
     * AmneziaWG-обфускация под plain-WireGuard сервер Cloudflare.
     *
     * Cloudflare НЕ запускает AmneziaWG, поэтому менять байты самого WireGuard
     * нельзя: S1..S4 (префиксы handshake) и H1..H4 (типы сообщений) обязаны быть
     * стандартными, иначе сервер не распарсит пакет. Остаётся то, что сервер
     * молча игнорирует:
     *   Jc/Jmin/Jmax — пачка мусорных датаграмм перед handshake;
     *   I1..I5       — «спец-пакеты» под чужой протокол (QUIC/TLS/DNS/шум).
     * DPI видит случайный UDP-поток, а не сигнатуру WireGuard.
     *
     * Jc/Jmin/Jmax и все I-пакеты генерируются заново на каждую сборку
     * конфига: фиксированные байты — это готовый фингерпринт, по нему и банят.
     */
    private static List<String> buildAwg(boolean masking, MaskOpts o) {
        List<String> out = new ArrayList<>();
        if (!masking) return out; // обычный WireGuard
        if (o == null) o = new MaskOpts();

        // для Cloudflare всегда стандартные типы сообщений и нулевые паддинги
        out.add("S1 = 0");
        out.add("S2 = 0");
        out.add("S3 = 0");
        out.add("S4 = 0");
        out.add("H1 = 1");
        out.add("H2 = 2");
        out.add("H3 = 3");
        out.add("H4 = 4");

        // J-параметры «пляшут» вокруг базы на jitter%: фиксированные размеры —
        // это готовый фингерпринт, по нему DPI и ловит.
        int jc = clamp(o.jc + RNG.nextInt(3) - 1, 1, 64);
        int jmin = spread(o.jmin, o.jitter, 1, 1200);
        int jmax = clamp(spread(o.jmax, o.jitter, jmin + 10, 1500), jmin + 10, 1500);
        if (o.aggressive) jc = clamp(jc + 4 + RNG.nextInt(8), 1, 64);
        out.add("Jc = " + jc);
        out.add("Jmin = " + jmin);
        out.add("Jmax = " + jmax);

        // состав обманок: под чужой протокол + чистый шум; число задаёт пользователь.
        // Ключи I1..In обязаны идти подряд — поэтому нумеруем по порядку.
        // amneziawg-go (send.go) шлёт ipackets[0..4] (I1..I5) ПЕРЕД Jc и самим
        // handshake, поэтому I1 — первая датаграмма после паузы. Шум (<r>/<rc>/
        // <rd>/<t>) имеет случайный первый байт и с шансом 4/256 начинается с
        // типа WireGuard 0x01..0x04 — подарок DPI. Поэтому I1 всегда протокольная
        // обманка (QUIC/TLS/IKE/STUN/DTLS/DNS/NTP), а I2..In мешаются из остатка.
        List<String> proto = new ArrayList<>();
        if (o.fakeQuic) proto.add(quicLikeInitial());
        if (o.fakeTls) proto.add(tlsLikeHello(o.randomSni));
        if (o.fakeIke) proto.add(ikeLikeInit());
        if (o.fakeStun) proto.add(stunLikeBind());
        if (o.fakeDtls) proto.add(dtlsLikeHello());
        if (o.fakeDns) proto.add(dnsLikeQuery());
        if (o.fakeNtp) proto.add(ntpLikeQuery());
        List<String> noise = new ArrayList<>();
        // шумовые обманки всегда в пуле: набор и порядок I1..I5 меняются
        // каждый коннект, а не повторяют один и тот же список протоколов
        for (int i = 0; i < 5; i++) noise.add(noiseDecoy());
        List<String> decoys = new ArrayList<>();
        if (!proto.isEmpty()) {
            int p = RNG.nextInt(proto.size());
            decoys.add(proto.remove(p));
        }
        decoys.addAll(proto);
        decoys.addAll(noise);
        // антибан: порядок I2..In мешаем — иначе после первой всегда одна и та же
        // последовательность протоколов, и это снова устойчивый фингерпринт для DPI
        if (o.shuffleDecoys && decoys.size() > 2) {
            for (int i = decoys.size() - 1; i > 1; i--) {
                int j = 1 + RNG.nextInt(i);
                String tmp = decoys.get(i);
                decoys.set(i, decoys.get(j));
                decoys.set(j, tmp);
            }
        }
        // AmneziaWG знает ровно I1..I5 — больше пяти не поставить
        int n = o.decoys + RNG.nextInt(3) - 1;
        if (o.aggressive && RNG.nextInt(2) == 0) n++;
        n = clamp(n, 2, Math.min(decoys.size(), 5));
        for (int i = 0; i < n; i++) out.add("I" + (i + 1) + " = " + decoys.get(i));
        return out;
    }

    /** случайная шумовая обманка цепочкой тегов amneziawg v3
     *  (b — байты, r — случайные байты, rc — буквы, rd — цифры, t — время). */
    private static String noiseDecoy() {
        switch (RNG.nextInt(6)) {
            case 0: return "<r " + (12 + RNG.nextInt(60)) + ">";
            case 1: return "<b 0x" + hex(14 + RNG.nextInt(34)) + "><r " + (4 + RNG.nextInt(20)) + ">";
            case 2: return "<rc " + (10 + RNG.nextInt(26)) + "><rd " + (4 + RNG.nextInt(8)) + ">";
            case 3: return "<rd " + (8 + RNG.nextInt(20)) + "><t><r " + (4 + RNG.nextInt(16)) + ">";
            case 4: return "<t><b 0x" + hex(10 + RNG.nextInt(30)) + ">";
            default: return "<rc " + (8 + RNG.nextInt(16)) + "><b 0x" + hex(8 + RNG.nextInt(24)) + "><t>";
        }
    }

    /**
     * Перекладывает обфускацию в готовом конфиге перед подключением.
     * Нужно для импортированных/встроенных WARP-конфигов: их I/J-параметры
     * статичны и уже сидят в фингерпринтах DPI, поэтому каждый коннект получает
     * свежий набор обманок. Обычный WireGuard и чужие серверы не трогаем.
     */
    static String hardenForDpi(String raw, boolean masking) {
        return hardenForDpi(raw, masking, false, null);
    }

    static String hardenForDpi(String raw, boolean masking, boolean forceCloudflare) {
        return hardenForDpi(raw, masking, forceCloudflare, null);
    }

    static String hardenForDpi(String raw, boolean masking, boolean forceCloudflare, MaskOpts opts) {
        if (raw == null || !masking) return raw;
        String low = raw.toLowerCase(Locale.ROOT);
        boolean cf = forceCloudflare
                || low.contains("cloudflareclient.com")
                || raw.contains("162.159.") || raw.contains("188.114.")
                || low.contains("\nreserved") || low.startsWith("reserved");
        if (!cf) return raw;

        List<String> awg = buildAwg(true, opts);
        String[] lines = raw.replace("\r\n", "\n").split("\n", -1);
        StringBuilder sb = new StringBuilder(raw.length() + 512);
        boolean inIface = false;
        boolean injected = false;
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                inIface = t.equalsIgnoreCase("[Interface]");
                sb.append(line).append('\n');
                if (inIface) {
                    for (String a : awg) sb.append(a).append('\n');
                    injected = true;
                }
                continue;
            }
            if (inIface && isAwgKey(t)) continue;
            if (inIface) {
                int eq = t.indexOf('=');
                if (eq > 0 && t.substring(0, eq).trim().equalsIgnoreCase("persistentkeepalive")) {
                    sb.append(jitterKeepaliveLine(t)).append('\n');
                    continue;
                }
            }
            sb.append(line).append('\n');
        }
        if (!injected) {
            for (String a : awg) sb.append(a).append('\n');
        }
        return sb.toString();
    }

    private static int parseIntSafe(String s, int fallback) {
        try { return Integer.parseInt(s); } catch (Throwable t) { return fallback; }
    }

    /** PersistentKeepalive ±5 с на каждый коннект; 0 (выключен) не трогаем. */
    private static String jitterKeepaliveLine(String line) {
        int eq = line.indexOf('=');
        if (eq < 0) return line;
        int val = parseIntSafe(line.substring(eq + 1).trim(), 0);
        if (val <= 0) return line;
        return "PersistentKeepalive = " + clamp(val + RNG.nextInt(11) - 5, 10, 3600);
    }

    private static boolean isAwgKey(String line) {
        int eq = line.indexOf('=');
        if (eq < 0) return false;
        String k = line.substring(0, eq).trim().toUpperCase(Locale.ROOT);
        if (k.equals("JC") || k.equals("JMIN") || k.equals("JMAX")) return true;
        if (k.length() != 2) return false;
        char c = k.charAt(0);
        char n = k.charAt(1);
        if (n < '1' || n > '5') return false;
        return c == 'S' || c == 'H' || c == 'I';
    }

    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    private static String hex(int n) {
        byte[] b = new byte[n];
        RNG.nextBytes(b);
        return toHex(b);
    }

    /** Минимально валидный заголовок QUIC Initial (long header), payload мусорный. */
    private static String quicLikeInitial() {
        byte[] dcid = new byte[8];
        RNG.nextBytes(dcid);
        int payload = 400 + RNG.nextInt(700);
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "%02x", 0xC0 | RNG.nextInt(16))); // long header
        sb.append("00000001");          // version 1
        sb.append("08").append(toHex(dcid)); // dcid len 8 + dcid
        sb.append("00");                // scid len 0
        sb.append("00");                // token len 0
        sb.append(String.format(Locale.ROOT, "%04x", 0x4000 | (payload & 0x3FFF)));
        sb.append(hex(payload));
        return "<b 0x" + sb + ">";
    }

    /** правдоподобные SNI: TLS-обманка выглядит как рукопожатие к популярному сайту. */
    private static final String[] SNI_POOL = {
            "www.microsoft.com", "update.microsoft.com", "login.live.com",
            "login.microsoftonline.com", "outlook.office365.com",
            "www.google.com", "fonts.gstatic.com", "www.bing.com",
            "i.ytimg.com", "rr1---sn.googlevideo.com",
            "cdn.jsdelivr.net", "www.cloudflare.com", "cdn.cloudflare.net",
            "static.cloudflareinsights.com", "cdnjs.cloudflare.com",
            "www.apple.com", "ocsp.apple.com", "www.icloud.com", "updates.cdn-apple.com",
            "www.amazon.com", "telemetry.mozilla.org",
            "github.com", "api.github.com", "objects.githubusercontent.com",
            "www.netflix.com", "www.instagram.com", "static.xx.fbcdn.net",
            "graph.facebook.com", "www.whatsapp.com", "v.whatsapp.net",
            "www.dropbox.com", "www.linkedin.com", "www.wikipedia.org",
            "upload.wikimedia.org", "cdn.discordapp.com", "discord.com",
            "steamcommunity.com", "store.steampowered.com",
            "api.telegram.org", "t.me", "www.tiktok.com",
            "www.speedtest.net", "yastatic.net", "mc.yandex.ru",
            "www.ozon.ru", "cdn1.ozone.ru", "www.wildberries.ru"
    };

    private static final String[] CIPHER_POOL = {
            "1301", "1302", "1303", "c02b", "c02f", "c030", "cca8", "cca9", "009c", "002f"
    };

    /**
     * TLS ClientHello. Если sni — собирается настоящий ClientHello с расширением
     * server_name и живым именем из пула; случайные session id, набор шифров и
     * padding-расширение меняют размер и байты каждого пакета. Иначе — «шумовой»
     * вариант с валидным record-заголовком.
     */
    private static String tlsLikeHello(boolean sni) {
        if (!sni) {
            int bodyNo = 180 + RNG.nextInt(220);
            byte[] rndNo = new byte[bodyNo];
            RNG.nextBytes(rndNo);
            StringBuilder s0 = new StringBuilder();
            s0.append("160301");
            s0.append(String.format(Locale.ROOT, "%04x", (bodyNo + 4) & 0xFFFF));
            s0.append("01");
            s0.append(String.format(Locale.ROOT, "%06x", bodyNo & 0xFFFFFF));
            s0.append(toHex(rndNo));
            return "<b 0x" + s0 + ">";
        }

        byte[] name = SNI_POOL[RNG.nextInt(SNI_POOL.length)].getBytes(StandardCharsets.US_ASCII);
        int nameLen = name.length;
        int listLen = 1 + 2 + nameLen;          // name_type + name_len + имя
        int sniExtLen = 2 + listLen;            // server_name_list с префиксом длины
        int sniExtBlock = 4 + sniExtLen;        // extension: type(2) + len(2) + тело
        int nCiphers = 1 + RNG.nextInt(4);
        int cipherBytes = 2 + nCiphers * 2;     // длина списка + наборы
        int sidLen = RNG.nextInt(2) == 0 ? 0 : 32;
        int padLen = RNG.nextInt(2) == 0 ? 0 : RNG.nextInt(260);
        int padBlock = padLen > 0 ? 4 + padLen : 0;
        int extBlock = sniExtBlock + padBlock;
        // ver + random + sid_len + sid + ciphers + comp(2) + ext_len(2) + exts
        int hsLen = 2 + 32 + 1 + sidLen + cipherBytes + 2 + 2 + extBlock;
        int recLen = hsLen + 4;
        byte[] rnd = new byte[32];
        RNG.nextBytes(rnd);

        StringBuilder sb = new StringBuilder(hsLen * 2 + 64);
        sb.append("160301");
        sb.append(String.format(Locale.ROOT, "%04x", recLen & 0xFFFF));
        sb.append("01");
        sb.append(String.format(Locale.ROOT, "%06x", hsLen & 0xFFFFFF));
        sb.append("0303");                                     // версия клиента
        sb.append(toHex(rnd));                                 // client random
        sb.append(String.format(Locale.ROOT, "%02x", sidLen));
        if (sidLen > 0) {
            byte[] sid = new byte[sidLen];
            RNG.nextBytes(sid);
            sb.append(toHex(sid));                             // session id
        }
        sb.append(String.format(Locale.ROOT, "%04x", nCiphers * 2));
        for (int i = 0; i < nCiphers; i++) sb.append(CIPHER_POOL[RNG.nextInt(CIPHER_POOL.length)]);
        sb.append("0100");                                     // compression: null
        sb.append(String.format(Locale.ROOT, "%04x", extBlock & 0xFFFF));
        sb.append("0000");                                     // расширение server_name
        sb.append(String.format(Locale.ROOT, "%04x", sniExtLen & 0xFFFF));
        sb.append(String.format(Locale.ROOT, "%04x", listLen & 0xFFFF));
        sb.append("00");                                       // name_type: host_name
        sb.append(String.format(Locale.ROOT, "%04x", nameLen & 0xFFFF));
        sb.append(toHex(name));
        if (padLen > 0) {
            sb.append("0015");                                 // padding extension
            sb.append(String.format(Locale.ROOT, "%04x", padLen & 0xFFFF));
            for (int i = 0; i < padLen; i++) sb.append("00");
        }
        return "<b 0x" + sb + ">";
    }

    private static final String DNS_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";

    /** DNS-запрос: обычный (RD=1) или mDNS-подобный, имя из валидных LDH-символов. */
    private static String dnsLikeQuery() {
        boolean mdns = RNG.nextInt(2) == 0;
        int n = 5 + RNG.nextInt(9);
        char[] label = new char[n];
        label[0] = (char) ('a' + RNG.nextInt(26));
        for (int i = 1; i < n; i++) label[i] = DNS_ALPHABET.charAt(RNG.nextInt(DNS_ALPHABET.length()));
        byte[] id = new byte[2];
        RNG.nextBytes(id);
        StringBuilder sb = new StringBuilder();
        sb.append(toHex(id));
        sb.append(mdns ? "0000" : "0100");
        sb.append("0001000000000000");  // qd=1
        sb.append(String.format(Locale.ROOT, "%02x", n));
        sb.append(toHex(new String(label).getBytes(StandardCharsets.US_ASCII)));
        if (mdns) {
            sb.append("05");
            sb.append(toHex("local".getBytes(StandardCharsets.US_ASCII)));
        }
        sb.append("00");
        sb.append("0000010001");        // type A, class IN
        return "<b 0x" + sb + ">";
    }

    /**
     * IKEv2 SA_INIT (UDP/500): заголовок настоящий, внутри шум.
     * Порт 500 — родной для WARP/IPsec, поэтому такой пакет читается DPI как
     * легитимное начало IPsec-сессии, а не как «неизвестный UDP-мусор».
     * Структура: initiator SPI (8) + responder SPI (8, нули) + next payload (1)
     * + version (1, 0x20=IKEv2) + exchange (1, 0x22=IKE_SA_INIT) + flags (1)
     * + message id (4) + length (4, big-endian) = 28 байт заголовка.
     */
    private static String ikeLikeInit() {
        int body = 120 + RNG.nextInt(380);
        byte[] spi = new byte[8];
        RNG.nextBytes(spi);
        StringBuilder sb = new StringBuilder();
        sb.append(toHex(spi));
        sb.append("0000000000000000");
        sb.append("21");                                        // next payload: SA
        sb.append("20");                                        // version: IKEv2
        sb.append("22");                                        // exchange: IKE_SA_INIT
        sb.append("08");                                        // flags: initiator
        sb.append("00000000");                                  // message id
        sb.append(String.format(Locale.ROOT, "%08x", 28 + body)); // общая длина
        sb.append(hex(body));
        return "<b 0x" + sb + ">";
    }

    /**
     * STUN Binding Request — трафик голосовых/видеозвонков (WebRTC).
     * Структура: type(2)=0x0001 + length(2, кратно 4) + magic cookie(4)=0x2112A442
     * + transaction id(12) + случайные атрибуты.
     */
    private static String stunLikeBind() {
        byte[] txn = new byte[12];
        RNG.nextBytes(txn);
        int attrLen = 4 * (2 + RNG.nextInt(12));
        byte[] attr = new byte[attrLen];
        RNG.nextBytes(attr);
        StringBuilder sb = new StringBuilder();
        sb.append("0001");
        sb.append(String.format(Locale.ROOT, "%04x", attrLen & 0xFFFF));
        sb.append("2112a442");
        sb.append(toHex(txn));
        sb.append(toHex(attr));
        return "<b 0x" + sb + ">";
    }

    /**
     * DTLS ClientHello — медиапоток WebRTC/SRTP. Record-заголовок (content type
     * 0x16, DTLS 1.2 = 0xFEFD, epoch, sequence, length) + handshake-заголовок
     * клиента; внутри шум, чтобы пакет не был пустым.
     */
    private static String dtlsLikeHello() {
        int body = 180 + RNG.nextInt(300);
        byte[] rnd = new byte[body];
        RNG.nextBytes(rnd);
        StringBuilder sb = new StringBuilder();
        sb.append("16");                                        // content type: handshake
        sb.append("fefd");                                      // DTLS 1.2
        sb.append("0000");                                      // epoch
        sb.append("000000000000");                              // sequence number
        sb.append(String.format(Locale.ROOT, "%04x", (body + 12) & 0xFFFF));
        sb.append("01");                                        // client_hello
        sb.append(String.format(Locale.ROOT, "%06x", body & 0xFFFFFF));
        sb.append("0000");                                      // message_seq
        sb.append("000000");                                    // fragment_offset
        sb.append(String.format(Locale.ROOT, "%06x", body & 0xFFFFFF)); // fragment_length
        sb.append(toHex(rnd));
        return "<b 0x" + sb + ">";
    }

    /**
     * NTP-запрос (UDP/123): 48-байтовый пакет, первый байт 0x23
     * (LI=0, VN=4, Mode=3=client), остальное — нули плюс случайная метка
     * времени передатчика. NTP провайдеры почти никогда не блокируют.
     */
    private static String ntpLikeQuery() {
        byte[] pkt = new byte[48];
        RNG.nextBytes(pkt);
        pkt[0] = RNG.nextInt(2) == 0 ? (byte) 0x23 : (byte) 0x1b; // NTPv4/NTPv3 client
        for (int i = 1; i < 40; i++) pkt[i] = 0;
        return "<b 0x" + toHex(pkt) + ">";
    }

    private static String toHex(byte[] b) {
        char[] c = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) {
            int x = b[i] & 0xFF;
            c[i * 2] = HEX_DIGITS[x >> 4];
            c[i * 2 + 1] = HEX_DIGITS[x & 15];
        }
        return new String(c);
    }

    // ------------------------------------------------------------ helpers

    private static String field(String ini, String key) {
        if (ini == null) return "";
        for (String line : ini.replace("\r\n", "\n").split("\n")) {
            String t = line.trim();
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            if (t.substring(0, eq).trim().equalsIgnoreCase(key)) {
                return t.substring(eq + 1).trim();
            }
        }
        return "";
    }

    /** "1.2.3.4:2408" -> "1.2.3.4", "[::1]:500" -> "::1". */
    private static String hostOnly(String hp) {
        String v = hp.trim();
        if (v.startsWith("[")) {
            int end = v.indexOf(']');
            if (end > 0) return v.substring(1, end);
        }
        int colon = v.lastIndexOf(':');
        if (colon > 0 && v.indexOf(':') == colon) return v.substring(0, colon);
        return v;
    }

    /** Меняет только хост в Endpoint, порт сохраняет. Для профилей по странам. */
    public static String retarget(String raw, String host) {
        if (raw == null || host == null || host.isEmpty()) return raw;
        String ep = field(raw, "Endpoint");
        if (ep.isEmpty()) return raw;
        int colon = ep.lastIndexOf(':');
        String port = colon > 0 ? ep.substring(colon + 1) : String.valueOf(DEFAULT_PORT);
        String target = host + ":" + port;

        String[] lines = raw.replace("\r\n", "\n").split("\n", -1);
        StringBuilder sb = new StringBuilder(raw.length() + 32);
        for (String line : lines) {
            String t = line.trim();
            int eq = t.indexOf('=');
            if (eq > 0 && t.substring(0, eq).trim().equalsIgnoreCase("Endpoint")) {
                sb.append("Endpoint = ").append(target).append('\n');
            } else {
                sb.append(line).append('\n');
            }
        }
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') {
            sb.setLength(sb.length() - 1);
        }
        return sb.toString();
    }

    private static String nowRfc3339() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date());
    }

    // ------------------------------------------------------------ X25519 (RFC 7748)

    private static byte[] x25519(byte[] k, byte[] u) {
        byte[] kb = k.clone();
        kb[0] &= (byte) 248;
        kb[31] &= (byte) 127;
        kb[31] |= (byte) 64;

        BigInteger x1 = leToBig(u);
        BigInteger x2 = ONE, z2 = ZERO, x3 = x1, z3 = ONE;
        int swap = 0;

        for (int t = 254; t >= 0; t--) {
            int kt = (kb[t >> 3] >> (t & 7)) & 1;
            swap ^= kt;
            if (swap == 1) {
                BigInteger tx = x2; x2 = x3; x3 = tx;
                BigInteger tz = z2; z2 = z3; z3 = tz;
            }
            swap = kt;

            BigInteger A = x2.add(z2).mod(P);
            BigInteger AA = A.multiply(A).mod(P);
            BigInteger B = x2.subtract(z2).mod(P);
            BigInteger BB = B.multiply(B).mod(P);
            BigInteger E = AA.subtract(BB).mod(P);
            BigInteger C = x3.add(z3).mod(P);
            BigInteger D = x3.subtract(z3).mod(P);
            BigInteger DA = D.multiply(A).mod(P);
            BigInteger CB = C.multiply(B).mod(P);

            BigInteger s1 = DA.add(CB).mod(P);
            x3 = s1.multiply(s1).mod(P);
            BigInteger s2 = DA.subtract(CB).mod(P);
            z3 = x1.multiply(s2.multiply(s2).mod(P)).mod(P);

            x2 = AA.multiply(BB).mod(P);
            BigInteger e = AA.add(A24.multiply(E).mod(P)).mod(P);
            z2 = E.multiply(e).mod(P);
        }

        if (swap == 1) {
            BigInteger tx = x2; x2 = x3; x3 = tx;
            BigInteger tz = z2; z2 = z3; z3 = tz;
        }
        BigInteger res = x2.multiply(z2.modPow(P.subtract(TWO), P)).mod(P);
        return bigToLe(res);
    }

    private static BigInteger leToBig(byte[] b) {
        byte[] r = new byte[b.length];
        for (int i = 0; i < b.length; i++) r[i] = b[b.length - 1 - i];
        return new BigInteger(1, r);
    }

    private static byte[] bigToLe(BigInteger v) {
        byte[] be = v.toByteArray();
        byte[] out = new byte[32];
        for (int i = 0; i < be.length && i < 32; i++) {
            out[i] = be[be.length - 1 - i];
        }
        return out;
    }

    // ------------------------------------------------------------ http helpers

    private static String b64(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    private static String post(String url, String cfv, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        // короткие таймауты: если API режут — не ждём 25с, быстрее уходим в шаблон
        c.setConnectTimeout(5000);
        c.setReadTimeout(7000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("CF-Client-Version", cfv);
        c.setRequestProperty("User-Agent", UA);
        try {
            OutputStream os = c.getOutputStream();
            os.write(body.getBytes(StandardCharsets.UTF_8));
            os.close();
            int code = c.getResponseCode();
            boolean ok = code >= 200 && code < 300;
            String text = readAll(ok ? c.getInputStream() : c.getErrorStream());
            if (!ok) throw new IllegalStateException("http " + code + " " + text);
            return text;
        } finally {
            c.disconnect();
        }
    }

    /** предел ответа API: JSON регистрации ~2 КБ, всё что больше — мусор/подмена */
    private static final int MAX_RESPONSE = 1024 * 1024;

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_RESPONSE) throw new IllegalStateException("ответ API больше " + (MAX_RESPONSE / 1024) + " КБ");
            bos.write(buf, 0, n);
        }
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
