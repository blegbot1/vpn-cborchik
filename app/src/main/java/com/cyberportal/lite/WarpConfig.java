package com.cyberportal.lite;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Разбор WARP / WireGuard / AmneziaWG INI.
 * Сырой текст отдаётся в awg-go как есть (с AWG-ключами), а поля
 * Address/DNS/MTU/AllowedIPs нужны, чтобы собрать VpnService TUN.
 */
public final class WarpConfig {

    public final String raw;
    public final List<String> addresses = new ArrayList<>();
    public final List<String> dns = new ArrayList<>();
    public final List<String> allowedIps = new ArrayList<>();
    public int mtu = 1280;

    private WarpConfig(String raw) {
        this.raw = raw;
    }

    public static WarpConfig parse(String input) {
        if (input == null || input.trim().isEmpty()) {
            throw new IllegalArgumentException("конфиг пустой — nothing to connect");
        }
        String raw = input.replace("\r\n", "\n").trim();
        // поддержка wg:// / wireguard:// ссылки с инлайн-конфигом
        if (raw.toLowerCase(Locale.ROOT).startsWith("wg://")
                || raw.toLowerCase(Locale.ROOT).startsWith("wireguard://")) {
            int nl = raw.indexOf('\n');
            raw = nl >= 0 ? raw.substring(nl + 1).trim() : "";
        }
        String low = raw.toLowerCase(Locale.ROOT);
        if (!low.contains("[interface]")) {
            throw new IllegalArgumentException("битый конфиг: нет секции [Interface]");
        }
        if (!low.contains("[peer]")) {
            throw new IllegalArgumentException("битый конфиг: нет секции [Peer]");
        }
        WarpConfig c = new WarpConfig(raw);
        String section = "";
        boolean hasPrivateKey = false;
        boolean hasPublicKey = false;
        boolean hasEndpoint = false;
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#") || t.startsWith(";")) continue;
            if (t.startsWith("[")) { section = t.toLowerCase(Locale.ROOT); continue; }
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            String key = t.substring(0, eq).trim().toLowerCase(Locale.ROOT).replace(" ", "");
            String val = t.substring(eq + 1).trim();
            if (section.startsWith("[interface")) {
                if (key.equals("privatekey")) hasPrivateKey = true;
                if (key.equals("address")) addAll(c.addresses, val);
                else if (key.equals("dns")) addAll(c.dns, val);
                else if (key.equals("mtu")) {
                    try {
                        int m = Integer.parseInt(val.trim());
                        if (m >= 576 && m <= 9000) c.mtu = m;
                    } catch (Exception ignored) { }
                }
            } else if (section.startsWith("[peer")) {
                if (key.equals("publickey")) hasPublicKey = true;
                if (key.equals("endpoint")) hasEndpoint = true;
                if (key.equals("allowedips")) addAll(c.allowedIps, val);
            }
        }
        if (!hasPrivateKey) throw new IllegalArgumentException("битый конфиг: нет PrivateKey в [Interface]");
        if (!hasPublicKey) throw new IllegalArgumentException("битый конфиг: нет PublicKey в [Peer]");
        if (!hasEndpoint) throw new IllegalArgumentException("битый конфиг: нет Endpoint в [Peer]");
        if (c.addresses.isEmpty()) throw new IllegalArgumentException("битый конфиг: нет Address в [Interface]");
        if (c.dns.isEmpty()) {
            c.dns.add("1.1.1.1");
            c.dns.add("1.0.0.1");
        }
        if (c.allowedIps.isEmpty()) {
            c.allowedIps.add("0.0.0.0/0");
            c.allowedIps.add("::/0");
        }
        return c;
    }

    private static void addAll(List<String> out, String csv) {
        for (String x : csv.split(",")) {
            String s = x.trim();
            if (!s.isEmpty()) out.add(s);
        }
    }
}
