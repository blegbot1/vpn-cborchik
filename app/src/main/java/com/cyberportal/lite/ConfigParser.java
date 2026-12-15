package com.cyberportal.lite;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.StringReader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Parses share links (vless / vmess / trojan / ss) into an Xray JSON config and
 * sanitizes WireGuard/WARP configs for the userspace tunnel parser.
 */
public final class ConfigParser {

    public static final int SOCKS_PORT = 10808;

    private ConfigParser() {
    }

    public static String detect(String raw) {
        String s = raw == null ? "" : raw.trim();
        String low = s.toLowerCase(Locale.ROOT);
        if (low.startsWith("wg://") || low.startsWith("wireguard://")) {
            return ConfigItem.TYPE_WARP;
        }
        if (low.contains("[interface]") && (low.contains("[peer]") || low.contains("privatekey") || low.contains("private key"))) {
            return ConfigItem.TYPE_WARP;
        }
        if (low.startsWith("vless://") || low.startsWith("vmess://")
                || low.startsWith("trojan://") || low.startsWith("ss://")
                || low.startsWith("socks://") || low.startsWith("http://")) {
            return ConfigItem.TYPE_XRAY;
        }
        throw new IllegalArgumentException("неизвестный формат (жду WireGuard/WARP или vless/vmess/trojan/ss)");
    }

    public static String nameOf(String raw) {
        String s = raw.trim();
        int hash = s.indexOf('#');
        if (hash >= 0) {
            String frag = urlDecode(s.substring(hash + 1));
            if (!frag.isEmpty()) return frag;
        }
        try {
            HostPort hp = splitHostPort(schemeBody(s));
            if (hp != null && !hp.host.isEmpty()) return hp.host;
        } catch (Exception ignored) {
        }
        return "config";
    }

    // ---------------------------------------------------------------- WARP
    // Разбор WARP/WireGuard/AmneziaWG для TUN и awg-go — в WarpConfig.java.

    // ---------------------------------------------------------------- XRAY

    public static String toXrayJson(String raw) throws Exception {
        String s = raw.trim();
        String low = s.toLowerCase(Locale.ROOT);

        JSONObject outbound;
        if (low.startsWith("vless://")) outbound = vless(s);
        else if (low.startsWith("vmess://")) outbound = vmess(s);
        else if (low.startsWith("trojan://")) outbound = trojan(s);
        else if (low.startsWith("ss://")) outbound = shadowsocks(s);
        else if (low.startsWith("socks://")) outbound = socks(s);
        else if (low.startsWith("http://")) outbound = http(s);
        else throw new IllegalArgumentException("неизвестный формат");

        JSONObject root = new JSONObject();
        root.put("log", new JSONObject().put("loglevel", "warning"));

        JSONArray inbounds = new JSONArray();
        JSONObject socksIn = new JSONObject();
        socksIn.put("tag", "socks-in");
        socksIn.put("listen", "127.0.0.1");
        socksIn.put("port", SOCKS_PORT);
        socksIn.put("protocol", "socks");
        JSONObject inSettings = new JSONObject();
        inSettings.put("auth", "noauth");
        inSettings.put("udp", true);
        inSettings.put("ip", "127.0.0.1");
        socksIn.put("settings", inSettings);
        JSONObject sniffing = new JSONObject();
        sniffing.put("enabled", true);
        sniffing.put("destOverride", new JSONArray().put("http").put("tls"));
        socksIn.put("sniffing", sniffing);
        inbounds.put(socksIn);
        root.put("inbounds", inbounds);

        JSONArray outbounds = new JSONArray();
        outbounds.put(outbound);
        outbounds.put(new JSONObject().put("tag", "direct").put("protocol", "freedom"));
        outbounds.put(new JSONObject().put("tag", "block").put("protocol", "blackhole"));
        root.put("outbounds", outbounds);

        return root.toString();
    }

    private static JSONObject vless(String s) throws Exception {
        String body = s.substring("vless://".length());
        Map<String, String> q = new HashMap<>();
        BodyParts p = splitBody(body, q);
        String uuid = urlDecode(p.user);
        HostPort hp = p.hostPort;
        if (uuid.isEmpty() || hp.host.isEmpty()) throw new IllegalArgumentException("битая vless ссылка");

        JSONObject user = new JSONObject();
        user.put("id", uuid);
        user.put("encryption", "none");
        user.put("level", 0);
        String flow = q.get("flow");
        if (flow != null && !flow.isEmpty()) user.put("flow", flow);
        JSONObject vnext = new JSONObject();
        vnext.put("address", hp.host);
        vnext.put("port", hp.port > 0 ? hp.port : 443);
        vnext.put("users", new JSONArray().put(user));

        JSONObject settings = new JSONObject();
        settings.put("vnext", new JSONArray().put(vnext));

        JSONObject ob = new JSONObject();
        ob.put("tag", "proxy");
        ob.put("protocol", "vless");
        ob.put("settings", settings);
        ob.put("streamSettings", streamFromQuery(q, hp.host));
        return ob;
    }

    private static JSONObject vmess(String s) throws Exception {
        String b = s.substring("vmess://".length()).trim();
        int hash = b.indexOf('#');
        if (hash >= 0) b = b.substring(0, hash);
        JSONObject v = new JSONObject(b64(b));
        String host = v.optString("add");
        int port = v.optInt("port", 443);
        String id = v.optString("id");
        if (host.isEmpty() || id.isEmpty()) throw new IllegalArgumentException("битая vmess ссылка");

        JSONObject user = new JSONObject();
        user.put("id", id);
        user.put("alterId", v.optInt("aid", 0));
        user.put("security", v.optString("scy", "auto"));
        user.put("level", 0);
        JSONObject vnext = new JSONObject();
        vnext.put("address", host);
        vnext.put("port", port);
        vnext.put("users", new JSONArray().put(user));

        JSONObject ob = new JSONObject();
        ob.put("tag", "proxy");
        ob.put("protocol", "vmess");
        ob.put("settings", new JSONObject().put("vnext", new JSONArray().put(vnext)));

        Map<String, String> q = new HashMap<>();
        q.put("type", v.optString("net", "tcp"));
        String tls = v.optString("tls", "");
        q.put("security", tls.isEmpty() ? "none" : "tls");
        q.put("host", v.optString("host", ""));
        q.put("path", v.optString("path", ""));
        q.put("sni", v.optString("sni", ""));
        q.put("alpn", v.optString("alpn", ""));
        q.put("fp", v.optString("fp", ""));
        q.put("serviceName", v.optString("path", ""));
        ob.put("streamSettings", streamFromQuery(q, host));
        return ob;
    }

    private static JSONObject trojan(String s) throws Exception {
        String body = s.substring("trojan://".length());
        Map<String, String> q = new HashMap<>();
        BodyParts p = splitBody(body, q);
        String pass = urlDecode(p.user);
        HostPort hp = p.hostPort;
        if (pass.isEmpty() || hp.host.isEmpty()) throw new IllegalArgumentException("битая trojan ссылка");

        JSONObject server = new JSONObject();
        server.put("address", hp.host);
        server.put("port", hp.port > 0 ? hp.port : 443);
        server.put("password", pass);
        server.put("level", 0);

        JSONObject ob = new JSONObject();
        ob.put("tag", "proxy");
        ob.put("protocol", "trojan");
        ob.put("settings", new JSONObject().put("servers", new JSONArray().put(server)));
        if (!q.containsKey("security")) q.put("security", "tls");
        ob.put("streamSettings", streamFromQuery(q, hp.host));
        return ob;
    }

    private static JSONObject shadowsocks(String s) throws Exception {
        String body = s.substring("ss://".length());
        int hash = body.indexOf('#');
        if (hash >= 0) body = body.substring(0, hash);
        int qi = body.indexOf('?');
        if (qi >= 0) body = body.substring(0, qi);

        String user;
        HostPort hp;
        int at = body.lastIndexOf('@');
        if (at >= 0) {
            String ui = body.substring(0, at);
            if (!ui.contains(":")) ui = b64(ui);
            user = urlDecode(ui);
            hp = splitHostPort(body.substring(at + 1));
        } else {
            String decoded = b64(body);
            int at2 = decoded.lastIndexOf('@');
            if (at2 < 0) throw new IllegalArgumentException("битая ss ссылка");
            user = decoded.substring(0, at2);
            hp = splitHostPort(decoded.substring(at2 + 1));
        }
        int colon = user.indexOf(':');
        if (colon < 0) throw new IllegalArgumentException("битая ss ссылка");
        String method = user.substring(0, colon);
        String password = user.substring(colon + 1);
        if (hp == null || hp.host.isEmpty()) throw new IllegalArgumentException("битая ss ссылка");

        JSONObject server = new JSONObject();
        server.put("address", hp.host);
        server.put("port", hp.port > 0 ? hp.port : 8388);
        server.put("method", method);
        server.put("password", password);
        server.put("uot", true);
        server.put("level", 0);

        JSONObject ob = new JSONObject();
        ob.put("tag", "proxy");
        ob.put("protocol", "shadowsocks");
        ob.put("settings", new JSONObject().put("servers", new JSONArray().put(server)));
        ob.put("streamSettings", new JSONObject().put("network", "tcp"));
        return ob;
    }

    private static JSONObject socks(String s) throws Exception {
        BodyParts p = splitBody(s.substring("socks://".length()), new HashMap<String, String>());
        String user = urlDecode(p.user);
        JSONObject server = new JSONObject();
        server.put("address", p.hostPort.host);
        server.put("port", p.hostPort.port > 0 ? p.hostPort.port : 1080);
        if (!user.isEmpty()) {
            int c = user.indexOf(':');
            if (c >= 0) {
                server.put("users", new JSONArray().put(new JSONObject()
                        .put("user", user.substring(0, c))
                        .put("pass", user.substring(c + 1))));
            }
        }
        JSONObject ob = new JSONObject();
        ob.put("tag", "proxy");
        ob.put("protocol", "socks");
        ob.put("settings", new JSONObject().put("servers", new JSONArray().put(server)));
        return ob;
    }

    private static JSONObject http(String s) throws Exception {
        BodyParts p = splitBody(s.substring("http://".length()), new HashMap<String, String>());
        String user = urlDecode(p.user);
        JSONObject server = new JSONObject();
        server.put("address", p.hostPort.host);
        server.put("port", p.hostPort.port > 0 ? p.hostPort.port : 8080);
        if (!user.isEmpty()) {
            int c = user.indexOf(':');
            if (c >= 0) {
                server.put("users", new JSONArray().put(new JSONObject()
                        .put("user", user.substring(0, c))
                        .put("pass", user.substring(c + 1))));
            }
        }
        JSONObject ob = new JSONObject();
        ob.put("tag", "proxy");
        ob.put("protocol", "http");
        ob.put("settings", new JSONObject().put("servers", new JSONArray().put(server)));
        return ob;
    }

    // ---------------------------------------------------------------- stream settings

    private static JSONObject streamFromQuery(Map<String, String> q, String defaultHost) throws Exception {
        String net = q.getOrDefault("type", "tcp");
        if (net == null || net.isEmpty()) net = "tcp";
        String security = q.getOrDefault("security", "none");
        if (security == null || security.isEmpty()) security = "none";

        JSONObject stream = new JSONObject();
        stream.put("network", net);
        stream.put("security", security);

        String sni = firstNonEmpty(q.get("sni"), q.get("host"), defaultHost);
        String fp = q.get("fp");

        if ("tls".equals(security)) {
            JSONObject tls = new JSONObject();
            tls.put("serverName", sni);
            tls.put("allowInsecure", false);
            if (fp != null && !fp.isEmpty()) tls.put("fingerprint", fp);
            String alpn = q.get("alpn");
            if (alpn != null && !alpn.isEmpty()) {
                JSONArray a = new JSONArray();
                for (String x : alpn.split(",")) if (!x.trim().isEmpty()) a.put(x.trim());
                tls.put("alpn", a);
            }
            stream.put("tlsSettings", tls);
        } else if ("reality".equals(security)) {
            JSONObject r = new JSONObject();
            r.put("serverName", sni);
            r.put("fingerprint", fp == null || fp.isEmpty() ? "chrome" : fp);
            r.put("publicKey", q.getOrDefault("pbk", ""));
            r.put("shortId", q.getOrDefault("sid", ""));
            r.put("spiderX", q.getOrDefault("spx", "/"));
            stream.put("realitySettings", r);
        }

        if ("ws".equals(net)) {
            JSONObject ws = new JSONObject();
            ws.put("path", q.getOrDefault("path", "/"));
            String host = q.get("host");
            if (host != null && !host.isEmpty()) {
                ws.put("headers", new JSONObject().put("Host", host));
            }
            stream.put("wsSettings", ws);
        } else if ("grpc".equals(net)) {
            String service = firstNonEmpty(q.get("serviceName"), q.get("path"));
            stream.put("grpcSettings", new JSONObject().put("serviceName", service));
        } else if ("httpupgrade".equals(net)) {
            JSONObject hu = new JSONObject();
            hu.put("path", q.getOrDefault("path", "/"));
            String host = q.get("host");
            if (host != null && !host.isEmpty()) hu.put("host", host);
            stream.put("httpupgradeSettings", hu);
        } else if ("xhttp".equals(net)) {
            JSONObject x = new JSONObject();
            x.put("path", q.getOrDefault("path", "/"));
            String host = q.get("host");
            if (host != null && !host.isEmpty()) x.put("host", host);
            stream.put("xhttpSettings", x);
        } else if ("h2".equals(net) || "http".equals(net)) {
            JSONObject h2 = new JSONObject();
            h2.put("path", q.getOrDefault("path", "/"));
            String host = q.get("host");
            if (host != null && !host.isEmpty()) h2.put("host", new JSONArray().put(host));
            stream.put("httpSettings", h2);
        }
        return stream;
    }

    // ---------------------------------------------------------------- helpers

    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.isEmpty()) return v;
        return "";
    }

    private static String schemeBody(String s) {
        int i = s.indexOf("://");
        return i >= 0 ? s.substring(i + 3) : s;
    }

    private static final class HostPort {
        String host = "";
        int port = -1;
    }

    private static final class BodyParts {
        String user = "";
        HostPort hostPort = new HostPort();
    }

    private static BodyParts splitBody(String body, Map<String, String> queryOut) {
        int hash = body.indexOf('#');
        String frag = null;
        if (hash >= 0) {
            frag = urlDecode(body.substring(hash + 1));
            body = body.substring(0, hash);
        }
        int qi = body.indexOf('?');
        if (qi >= 0) {
            String q = body.substring(qi + 1);
            body = body.substring(0, qi);
            for (String pair : q.split("&")) {
                if (pair.isEmpty()) continue;
                int eq = pair.indexOf('=');
                if (eq < 0) {
                    queryOut.put(urlDecode(pair), "");
                } else {
                    queryOut.put(urlDecode(pair.substring(0, eq)), urlDecode(pair.substring(eq + 1)));
                }
            }
        }
        BodyParts p = new BodyParts();
        int at = body.lastIndexOf('@');
        if (at >= 0) {
            p.user = body.substring(0, at);
            body = body.substring(at + 1);
        } else if (frag != null) {
            p.user = "";
        }
        p.hostPort = splitHostPort(body);
        if (p.hostPort == null) p.hostPort = new HostPort();
        return p;
    }

    private static HostPort splitHostPort(String s) {
        if (s == null) return null;
        s = s.trim();
        HostPort hp = new HostPort();
        if (s.startsWith("[")) {
            int end = s.indexOf(']');
            if (end < 0) return null;
            hp.host = s.substring(1, end);
            if (end + 1 < s.length() && s.charAt(end + 1) == ':') {
                hp.port = parsePort(s.substring(end + 2));
            }
        } else {
            int colon = s.lastIndexOf(':');
            if (colon >= 0 && s.indexOf(':') == colon) {
                hp.host = s.substring(0, colon);
                hp.port = parsePort(s.substring(colon + 1));
            } else {
                hp.host = s;
            }
        }
        return hp;
    }

    private static int parsePort(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private static String urlDecode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    public static List<ConfigItem> parseMany(String blob) {
        List<ConfigItem> out = new ArrayList<>();
        String text = blob == null ? "" : blob.trim();
        if (text.isEmpty()) return out;
        if (!text.toLowerCase(Locale.ROOT).contains("://")) {
            String dec = b64(text);
            if (dec.toLowerCase(Locale.ROOT).contains("://")) text = dec;
        }
        // WireGuard/WARP INI — это один конфиг целиком, а не построчный список.
        String low = text.toLowerCase(Locale.ROOT);
        if (low.contains("[interface]")
                && (low.contains("[peer]") || low.contains("privatekey") || low.contains("private key"))) {
            try {
                out.add(new ConfigItem(ConfigItem.TYPE_WARP, wgName(text), text));
            } catch (Exception ignored) {
            }
            return out;
        }
        for (String line : text.split("\r?\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("//") || s.startsWith("#")) continue;
            try {
                out.add(new ConfigItem(detect(s), nameOf(s), s));
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /** Имя WG-конфига: host из Endpoint, иначе просто «WireGuard». */
    private static String wgName(String ini) {
        for (String line : ini.split("\r?\n")) {
            String t = line.trim();
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            if (!t.substring(0, eq).trim().equalsIgnoreCase("Endpoint")) continue;
            String ep = t.substring(eq + 1).trim();
            if (ep.startsWith("[")) {
                int end = ep.indexOf(']');
                if (end > 0) return ep.substring(1, end);
            }
            int colon = ep.lastIndexOf(':');
            if (colon > 0) ep = ep.substring(0, colon);
            if (!ep.isEmpty()) return ep;
        }
        return "WireGuard";
    }

    /** предел ответа подписки: защита от OOM на жирном/битом URL */
    private static final int MAX_FETCH = 8 * 1024 * 1024;

    /** fetch subscription (base64 or plain list of share links) */
    public static String httpGet(String url) throws Exception {
        // редиректы разворачиваем вручную: только http/https, не больше 5 прыжков,
        // и после первого прыжка — никаких loopback/private-адресов. Иначе сервер
        // подписки мог редиректом заставить загрузчик ходить на 127.0.0.1 (socks
        // движка) или в локальную сеть (SSRF).
        String cur = url;
        for (int hop = 0; hop <= 5; hop++) {
            java.net.URL u = new java.net.URL(cur);
            // только http/https: file:/jar:/ftp: раньше валили приложение ClassCastException
            String proto = u.getProtocol() == null ? "" : u.getProtocol().toLowerCase(Locale.ROOT);
            if (!proto.equals("http") && !proto.equals("https")) {
                throw new IllegalArgumentException("поддерживаются только http/https");
            }
            if (hop > 0) checkFetchHost(u);
            java.net.URLConnection raw = u.openConnection();
            if (!(raw instanceof java.net.HttpURLConnection)) {
                throw new IllegalArgumentException("не http-соединение");
            }
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) raw;
            c.setConnectTimeout(20000);
            c.setReadTimeout(25000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "vpn-cborchik/1.0");
            try {
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = c.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) throw new IllegalStateException("редирект без Location");
                    cur = new java.net.URL(u, loc).toString();
                    continue;
                }
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("http " + code);
                }
                return readAll(c.getInputStream());
            } finally {
                c.disconnect();
            }
        }
        throw new IllegalStateException("слишком много редиректов");
    }

    /** хост после редиректа не должен быть локальным/приватным */
    private static void checkFetchHost(java.net.URL u) throws Exception {
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty()) throw new IllegalArgumentException("пустой хост");
        if (host.equals("localhost") || host.endsWith(".localhost") || host.endsWith(".local")) {
            throw new IllegalArgumentException("локальный адрес запрещён: " + host);
        }
        java.net.InetAddress[] addrs;
        try {
            addrs = java.net.InetAddress.getAllByName(host);
        } catch (Exception e) {
            throw new IllegalArgumentException("не резолвится хост: " + host);
        }
        for (java.net.InetAddress a : addrs) {
            if (a == null) continue;
            if (a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                    || a.isAnyLocalAddress() || a.isMulticastAddress()) {
                throw new IllegalArgumentException("локальный адрес запрещён: " + host);
            }
        }
    }

    private static String readAll(java.io.InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        int total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_FETCH) throw new IllegalStateException("ответ больше " + (MAX_FETCH / 1024 / 1024) + " МБ");
            bos.write(buf, 0, n);
        }
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String b64(String s) {
        String t = s.trim().replaceAll("\\s+", "").replace('-', '+').replace('_', '/');
        int pad = (4 - t.length() % 4) % 4;
        for (int i = 0; i < pad; i++) t += "=";
        try {
            return new String(Base64.getDecoder().decode(t), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return s;
        }
    }

    public static List<String> describe(ConfigItem item) {
        List<String> out = new ArrayList<>();
        out.add(item.name);
        return out;
    }
}
