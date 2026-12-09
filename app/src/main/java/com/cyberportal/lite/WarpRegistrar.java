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

    private static final String[] AWG_KEYS = {
            "S1", "S2", "S3", "S4", "Jc", "Jmin", "Jmax", "H1", "H2", "H3", "H4",
            "I1", "I2", "I3", "I4", "I5"
    };

    private static List<String> buildAwg(String template, boolean masking) {
        List<String> out = new ArrayList<>();
        if (template == null || template.trim().isEmpty()) return out;

        if (masking) {
            // забираем обфускацию из шаблона, но S1..S4 всегда 0:
            // Cloudflare — обычный WireGuard, любой префикс в handshake его ломает.
            // Jc/I-пакеты — отдельные мусорные датаграммы, сервер их просто игнорирует,
            // зато DPI видит «не WireGuard» и реже режет поток.
            for (String k : AWG_KEYS) {
                String v = field(template, k);
                if (v.isEmpty()) continue;
                if (k.startsWith("S")) v = "0";
                out.add(k + " = " + v);
            }
            return out;
        }

        // без маскировки — только типы сообщений: H1..H4. если их нет, обычный WG.
        for (int i = 1; i <= 4; i++) {
            String v = field(template, "H" + i);
            if (!v.isEmpty()) out.add("H" + i + " = " + v);
        }
        return out;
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
