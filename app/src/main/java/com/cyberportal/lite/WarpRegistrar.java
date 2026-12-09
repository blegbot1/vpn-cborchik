package com.cyberportal.lite;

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
        int safeMtu = mtu >= 576 && mtu <= 9000 ? mtu : DEFAULT_MTU;
        int safePort = port > 0 && port < 65536 ? port : DEFAULT_PORT;
        int safeKa = keepalive < 0 ? DEFAULT_KEEPALIVE : Math.min(keepalive, 3600);
        String safeDns = dns == null || dns.trim().isEmpty() ? DEFAULT_DNS : dns.trim();

        String priv = "";
        String address = "";
        String peerKey = WARP_PEER_KEY;
        String reserved = "";
        String endpointHost = DEFAULT_ENDPOINT_HOST;
        boolean cloud = false;

        CloudResult cr = null;
        try {
            cr = tryCloudflare(safeMtu);
        } catch (Throwable ignore) {
        }
        if (cr != null) {
            priv = cr.privateKey;
            address = cr.address;
            peerKey = cr.peerKey;
            reserved = cr.reserved;
            endpointHost = cr.endpointHost;
            cloud = true;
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

        List<String> awg = buildAwg(tpl, masking);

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
     * Jc/Jmin/Jmax и часть I-пакетов рандомизируются на каждую генерацию:
     * фиксированные размеры — это готовый фингерпринт, по нему и банят.
     */
    private static List<String> buildAwg(String template, boolean masking) {
        List<String> out = new ArrayList<>();
        if (!masking) return out; // обычный WireGuard

        // для Cloudflare всегда стандартные типы сообщений и нулевые паддинги
        out.add("S1 = 0");
        out.add("S2 = 0");
        out.add("S3 = 0");
        out.add("S4 = 0");
        out.add("H1 = 1");
        out.add("H2 = 2");
        out.add("H3 = 3");
        out.add("H4 = 4");

        int jmin = 48 + RNG.nextInt(73);              // 48..120
        int jmax = jmin + 300 + RNG.nextInt(501);     // jmin+300..jmin+800
        out.add("Jc = " + (4 + RNG.nextInt(9)));      // 4..12 мусорных пакетов
        out.add("Jmin = " + jmin);
        out.add("Jmax = " + jmax);

        // I1 (QUIC Initial) и I2/I4 (TLS/DNS-подобные) — структурные маски из
        // шаблона, они реально похожи на чужой протокол. I3/I5 рандомизируем.
        String i1 = template == null ? "" : field(template, "I1");
        String i2 = template == null ? "" : field(template, "I2");
        String i4 = template == null ? "" : field(template, "I4");
        out.add("I1 = " + (i1.isEmpty() ? quicLikeInitial() : i1));
        out.add("I2 = " + (i2.isEmpty() ? tlsLikeHello() : i2));
        out.add("I3 = <b 0x" + hex(12 + RNG.nextInt(20)) + ">");
        out.add("I4 = " + (i4.isEmpty() ? dnsLikeQuery() : i4));
        out.add("I5 = <r " + (6 + RNG.nextInt(22)) + ">");
        return out;
    }

    /**
     * Перекладывает обфускацию в готовом конфиге перед подключением.
     * Нужно для импортированных/встроенных WARP-конфигов: их I/J-параметры
     * статичны и уже сидят в фингерпринтах DPI, поэтому каждый коннект получает
     * свежий набор обманок. Обычный WireGuard и чужие серверы не трогаем.
     */
    static String hardenForDpi(String raw, boolean masking) {
        return hardenForDpi(raw, masking, false);
    }

    static String hardenForDpi(String raw, boolean masking, boolean forceCloudflare) {
        if (raw == null || !masking) return raw;
        String low = raw.toLowerCase(Locale.ROOT);
        boolean cf = forceCloudflare
                || low.contains("cloudflareclient.com")
                || raw.contains("162.159.") || raw.contains("188.114.")
                || low.contains("\nreserved") || low.startsWith("reserved");
        if (!cf) return raw;

        List<String> awg = buildAwg(raw, true);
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
            sb.append(line).append('\n');
        }
        if (!injected) {
            for (String a : awg) sb.append(a).append('\n');
        }
        return sb.toString();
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

    private static String hex(int n) {
        byte[] b = new byte[n];
        RNG.nextBytes(b);
        StringBuilder sb = new StringBuilder(n * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
        return sb.toString();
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

    /** TLS 1.2/1.3 ClientHello: валидный record-заголовок, внутри шум. */
    private static String tlsLikeHello() {
        int body = 180 + RNG.nextInt(220);
        byte[] rnd = new byte[body];
        RNG.nextBytes(rnd);
        StringBuilder sb = new StringBuilder();
        sb.append("160301");            // handshake + TLS1.0 record (совместимо)
        sb.append(String.format(Locale.ROOT, "%04x", (body + 4) & 0xFFFF));
        sb.append("01");                // client_hello
        sb.append(String.format(Locale.ROOT, "%06x", body & 0xFFFFFF));
        sb.append(toHex(rnd));
        return "<b 0x" + sb + ">";
    }

    /** DNS-запрос: заголовок + случайное имя, чтобы трафик читался как DNS. */
    private static String dnsLikeQuery() {
        byte[] id = new byte[2];
        RNG.nextBytes(id);
        byte[] label = new byte[4 + RNG.nextInt(10)];
        RNG.nextBytes(label);
        StringBuilder sb = new StringBuilder();
        sb.append(toHex(id));
        sb.append("0100");              // recursion desired
        sb.append("0001000000000000");  // qd=1
        sb.append(String.format(Locale.ROOT, "%02x", label.length & 0x3F));
        sb.append(toHex(label));
        sb.append("0000010001");        // type A, class IN
        return "<b 0x" + sb + ">";
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
        return sb.toString();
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

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
