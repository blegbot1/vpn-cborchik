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
import java.util.Base64;

/**
 * Локальная регистрация бесплатного WARP-ключа.
 *
 * Генерируем X25519-пару (чистый BigInteger, без внешних библиотек),
 * регистрируем публичный ключ в Cloudflare API и собираем готовый
 * WireGuard INI. Так WARP подключается без мёртвого посредника
 * warp-gen.cyb-portal.org и без заранее зашитого ключа.
 */
public final class WarpRegistrar {

    private static final String REG_URL = "https://api.cloudflareclient.com/v0i1909051800/reg";

    /** Curve25519: p = 2^255 - 19, a24 = 121665. */
    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger A24 = BigInteger.valueOf(121665);
    private static final BigInteger ZERO = BigInteger.ZERO;
    private static final BigInteger ONE = BigInteger.ONE;
    private static final BigInteger TWO = BigInteger.valueOf(2);

    private WarpRegistrar() {
    }

    public static final int DEFAULT_MTU = 1280;
    public static final int DEFAULT_PORT = 2408;
    public static final String DEFAULT_DNS = "1.1.1.1, 1.0.0.1";

    /** Регистрирует новый ключ и возвращает текст WARP-конфига. */
    public static String register() throws Exception {
        return register(DEFAULT_MTU, DEFAULT_PORT, DEFAULT_DNS);
    }

    /**
     * @param mtu  MTU интерфейса (1280 безопасный, 1360/1420 быстрее)
     * @param port первый порт peer'а (WARP: 2408/500/1701/4500)
     * @param dns  список DNS через запятую
     */
    public static String register(int mtu, int port, String dns) throws Exception {
        SecureRandom rnd = new SecureRandom();
        byte[] priv = new byte[32];
        rnd.nextBytes(priv);
        byte[] base = new byte[32];
        base[0] = 9;
        byte[] pub = x25519(priv, base);

        JSONObject body = new JSONObject()
                .put("key", b64(pub))
                .put("install_id", "")
                .put("fcm_token", "")
                .put("tos", "2021-09-14T00:00:00.000Z")
                .put("model", "PC")
                .put("type", "Android")
                .put("locale", "en_US");

        JSONObject root = new JSONObject(post(REG_URL, body.toString()));
        if (!root.optBoolean("success", false)) {
            throw new IllegalStateException("cloudflare: " + root.optJSONArray("errors"));
        }
        JSONObject result = root.getJSONObject("result");
        JSONObject config = result.getJSONObject("config");

        JSONObject interfaceCfg = config.optJSONObject("interface");
        JSONObject addrs = interfaceCfg == null ? null : interfaceCfg.optJSONObject("addresses");
        String v4 = addrs == null ? "" : addrs.optString("v4", "");
        String v6 = addrs == null ? "" : addrs.optString("v6", "");

        JSONArray peers = config.optJSONArray("peers");
        JSONObject peer = peers != null && peers.length() > 0 ? peers.getJSONObject(0) : null;
        if (peer == null) throw new IllegalStateException("cloudflare: нет peer");

        String peerPub = peer.optString("public_key", "");
        if (peerPub.isEmpty()) {
            peerPub = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=";
        }

        // WARP требует Reserved (3 байта из client_id), иначе handshake
        // уходит в никуда: Cloudflare молча дропает пакеты.
        String reserved = "";
        String clientId = config.optString("client_id", "");
        if (clientId.isEmpty()) clientId = result.optString("client_id", "");
        if (!clientId.isEmpty()) {
            try {
                byte[] cid = Base64.getDecoder().decode(clientId);
                if (cid.length >= 3) {
                    reserved = (cid[0] & 0xFF) + ", " + (cid[1] & 0xFF) + ", " + (cid[2] & 0xFF);
                }
            } catch (Throwable ignored) {
            }
        }

        String endpoint = "162.159.192.1:" + port;
        JSONObject ep = peer.optJSONObject("endpoint");
        if (ep != null) {
            String ev4 = ep.optString("v4", "");
            String host = ep.optString("host", "");
            if (!ev4.isEmpty()) {
                int colon = ev4.lastIndexOf(':');
                endpoint = (colon > 0 ? ev4.substring(0, colon) : ev4) + ":" + port;
            } else if (!host.isEmpty()) {
                int colon = host.lastIndexOf(':');
                endpoint = (colon > 0 ? host.substring(0, colon) : host) + ":" + port;
            }
        }

        StringBuilder addr = new StringBuilder();
        if (!v4.isEmpty()) addr.append(v4).append("/32");
        if (!v6.isEmpty()) {
            if (addr.length() > 0) addr.append(", ");
            addr.append(v6).append("/128");
        }

        StringBuilder sb = new StringBuilder();
        sb.append("[Interface]\n");
        sb.append("PrivateKey = ").append(b64(priv)).append('\n');
        if (addr.length() > 0) sb.append("Address = ").append(addr).append('\n');
        sb.append("DNS = ").append(dns == null || dns.trim().isEmpty() ? DEFAULT_DNS : dns).append('\n');
        sb.append("MTU = ").append(mtu <= 0 ? DEFAULT_MTU : mtu).append('\n');
        sb.append('\n');
        sb.append("[Peer]\n");
        sb.append("PublicKey = ").append(peerPub).append('\n');
        sb.append("AllowedIPs = 0.0.0.0/0, ::/0\n");
        sb.append("Endpoint = ").append(endpoint).append('\n');
        if (!reserved.isEmpty()) sb.append("Reserved = ").append(reserved).append('\n');
        sb.append("PersistentKeepalive = 25\n");
        return sb.toString();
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

    private static String post(String url, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(25000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("CF-Client-Version", "a-6.11-2223");
        c.setRequestProperty("User-Agent", "okhttp/3.12.1");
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
