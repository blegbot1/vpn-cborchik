package com.cyberportal.lite;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.IpPrefix;
import android.net.VpnService;
import android.os.Build;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Умный туннель: через VPN идут только сервисы, которые с российского IP
 * обычно не открываются. Остальной трафик (банки, госуслуги, VK, YouTube-поиск
 * нет — YouTube целиком) идёт напрямую.
 */
public final class SplitTunnel {

    public static final String KEY = "split_tunnel";
    private static final String PREFS = "cyberportal_lite";

    /**
     * Компактные префиксы заблокированных/режущихся сервисов.
     * Cloudflare WARP anycast (162.159.192/193/195, 188.114.96–99) сюда
     * специально не входит — иначе handshake уходит в сам туннель.
     */
    static final String[] CIDRS = {
            // WARP отдаёт DNS-ответы как 198.18.0.0/15 (виртуальные IP).
            // без этого префикса сайты резолвятся, но соединение уходит
            // мимо туннеля в никуда — YouTube/Instagram «висят» и падают.
            "198.18.0.0/15",
            // DNS через туннель, чтобы резолвились заблокированные имена
            "1.1.1.1/32", "1.0.0.1/32",
            "8.8.8.8/32", "8.8.4.4/32",
            // Google / YouTube
            "8.34.208.0/20", "8.35.192.0/20",
            "64.233.160.0/19", "66.102.0.0/20", "66.249.64.0/19",
            "72.14.192.0/18", "74.125.0.0/16",
            "108.177.0.0/17", "142.250.0.0/15",
            "172.217.0.0/16", "173.194.0.0/16",
            "209.85.128.0/17", "216.58.192.0/19",
            "216.239.32.0/19",
            // Meta: Instagram / Facebook / Threads
            "31.13.24.0/21", "31.13.64.0/18",
            "66.220.144.0/20", "69.63.176.0/20", "69.171.224.0/19",
            "157.240.0.0/16", "173.252.64.0/18",
            "179.60.192.0/22", "185.60.216.0/22", "204.15.20.0/22",
            // X / Twitter
            "104.244.40.0/21", "192.133.76.0/22",
            "199.16.156.0/22", "199.59.148.0/22",
            // Discord (голос + API; без 162.159.192/24 — это WARP)
            "66.22.192.0/18", "35.207.0.0/16", "35.215.0.0/16",
            "162.159.128.0/18", "162.159.200.0/21",
            // OpenAI / ChatGPT (Azure + часть CF)
            "104.18.32.0/20", "172.64.144.0/20",
            "20.97.188.0/24", "13.107.246.0/24",
            // Twitch
            "52.223.192.0/18", "99.181.64.0/18", "185.42.204.0/22",
            // Reddit
            "151.101.0.0/16", "199.232.0.0/16",
            // LinkedIn
            "13.107.42.0/24", "108.174.0.0/16",
            // Signal
            "13.51.0.0/16", "76.223.92.0/24",
            // TikTok / ByteDance (часто режут)
            "47.246.0.0/16", "110.76.21.0/24",
            // BBC / медиа
            "212.58.224.0/19",
            // GitHub (в РФ режут периодически), Spotify, Medium
            "140.82.112.0/20", "192.30.252.0/22", "185.199.108.0/22",
            "35.186.224.0/19", "78.46.48.0/20",
            "104.16.0.0/12", "172.64.0.0/13",
            // IPv6 Google / Meta / Cloudflare
            "2001:4860::/32", "2a00:1450::/29", "2a03:2880::/32",
            "2606:4700::/32", "2a06:98c0::/29"
    };

    private SplitTunnel() {
    }

    public static boolean enabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY, true);
    }

    public static void set(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(KEY, on).apply();
    }

    public static boolean toggle(Context ctx) {
        boolean next = !enabled(ctx);
        set(ctx, next);
        return next;
    }

    public static List<String> routes(String endpointHost) {
        List<String> out = new ArrayList<>(CIDRS.length);
        for (String cidr : CIDRS) {
            if (covers(cidr, endpointHost)) continue;
            out.add(cidr);
        }
        return out;
    }

    /** Маршруты VpnService вместо 0.0.0.0/0. */
    public static void applyRoutes(VpnService.Builder b, String endpointHost) {
        for (String cidr : routes(endpointHost)) {
            String[] p = splitCidr(cidr);
            if (p == null) continue;
            try {
                b.addRoute(p[0], Integer.parseInt(p[1]));
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * На Android 13+ исключаем anycast WARP из полного туннеля, чтобы
     * handshake не проваливался в чёрную дыру 0.0.0.0/0.
     */
    public static void excludeWarpEndpoints(VpnService.Builder b, String[] hosts) {
        if (Build.VERSION.SDK_INT < 33 || hosts == null) return;
        for (String h : hosts) {
            try {
                InetAddress a = InetAddress.getByName(h);
                b.excludeRoute(new IpPrefix(a, a.getAddress().length == 4 ? 32 : 128));
            } catch (Throwable ignored) {
            }
        }
    }

    public static String rewriteAllowedIps(String ini, String endpointHost) {
        if (ini == null) return null;
        String csv = String.join(", ", routes(endpointHost));
        String[] lines = ini.replace("\r\n", "\n").split("\n", -1);
        boolean done = false;
        StringBuilder sb = new StringBuilder(ini.length() + 512);
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            int eq = t.indexOf('=');
            if (eq > 0 && t.substring(0, eq).trim().equalsIgnoreCase("allowedips")) {
                sb.append("AllowedIPs = ").append(csv).append('\n');
                done = true;
            } else {
                sb.append(lines[i]).append('\n');
            }
        }
        if (!done) return ini;
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') {
            sb.setLength(sb.length() - 1);
        }
        return sb.toString();
    }

    static String[] splitCidr(String s) {
        int slash = s.indexOf('/');
        if (slash < 0) return new String[]{s, s.contains(":") ? "128" : "32"};
        return new String[]{s.substring(0, slash), s.substring(slash + 1)};
    }

    static boolean covers(String cidr, String ip) {
        if (ip == null || ip.isEmpty() || ip.contains(":")) return false;
        String[] p = splitCidr(cidr);
        if (p[0].contains(":")) return false;
        int prefix;
        try {
            prefix = Integer.parseInt(p[1]);
        } catch (Throwable t) {
            return false;
        }
        int addr = ipv4(p[0]);
        int host = ipv4(ip);
        if (addr == Integer.MIN_VALUE || host == Integer.MIN_VALUE) return false;
        if (prefix <= 0) return true;
        if (prefix >= 32) return addr == host;
        int mask = prefix == 0 ? 0 : -1 << (32 - prefix);
        return (addr & mask) == (host & mask);
    }

    private static int ipv4(String s) {
        String[] a = s.split("\\.");
        if (a.length != 4) return Integer.MIN_VALUE;
        try {
            int v = 0;
            for (String x : a) {
                int n = Integer.parseInt(x);
                if (n < 0 || n > 255) return Integer.MIN_VALUE;
                v = (v << 8) | n;
            }
            return v;
        } catch (Throwable t) {
            return Integer.MIN_VALUE;
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
