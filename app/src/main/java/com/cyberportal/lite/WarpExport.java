package com.cyberportal.lite;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Подготовка WARP-конфигов к экспорту в AmneziaWG / WireGuard / WG Tunnel.
 * По исходникам amneziawg-apple (TunnelConfiguration+WgQuickConfig.swift):
 * I1..I5, S3/S4, Jc/Jmin/Jmax, H1..H4 поддерживаются, а «Reserved» в [Peer] —
 * нет (бросает peerHasUnrecognizedKey и роняет импорт всего ZIP на iPhone).
 */
public final class WarpExport {

    private WarpExport() {
    }

    private static final Set<String> IFACE_PLAIN = new HashSet<>();
    private static final Set<String> PEER_PLAIN = new HashSet<>();
    private static final Pattern CODE_COMMENT = Pattern.compile("(?m)^\\s*#\\s*([A-Za-z]{2})\\s*$");

    static {
        IFACE_PLAIN.add("privatekey");
        IFACE_PLAIN.add("address");
        IFACE_PLAIN.add("dns");
        IFACE_PLAIN.add("mtu");
        IFACE_PLAIN.add("listenport");

        PEER_PLAIN.add("publickey");
        PEER_PLAIN.add("presharedkey");
        PEER_PLAIN.add("allowedips");
        PEER_PLAIN.add("endpoint");
        PEER_PLAIN.add("persistentkeepalive");
    }

    /**
     * keepMask=true: AmneziaWG (оставляем Jc/S/H/I, убираем только Reserved).
     * keepMask=false: чистый WireGuard / WG Tunnel (whitelist стандартных ключей WG).
     */
    public static String cleanConf(String raw, boolean keepMask) {
        if (raw == null) return null;
        String[] lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        String section = "";
        boolean hasPriv = false, hasPub = false, hasEp = false;
        StringBuilder sb = new StringBuilder(raw.length() + 64);
        for (String ln : lines) {
            String t = ln.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            String low = t.toLowerCase(Locale.ROOT);
            if (low.startsWith("[") && low.endsWith("]")) {
                if (low.equals("[interface]")) section = "iface";
                else if (low.equals("[peer]")) section = "peer";
                else section = "other";
                sb.append(low.equals("[interface]") ? "[Interface]" : low.equals("[peer]") ? "[Peer]" : t).append('\n');
                continue;
            }
            int eq = t.indexOf('=');
            if (eq <= 0) continue;
            String k = t.substring(0, eq).trim();
            String kl = k.toLowerCase(Locale.ROOT);
            String val = t.substring(eq + 1).trim();
            if (kl.equals("reserved")) continue;
            if (!keepMask) {
                if (section.equals("iface") && !IFACE_PLAIN.contains(kl)) continue;
                if (section.equals("peer") && !PEER_PLAIN.contains(kl)) continue;
                if (!section.equals("iface") && !section.equals("peer")) continue;
            } else if (kl.length() == 2 && kl.charAt(0) == 'i' && kl.charAt(1) >= '1' && kl.charAt(1) <= '5') {
                // '#' в значении I1..I5 обрезает строку в парсере iOS — не допускаем
                int hash = val.indexOf('#');
                if (hash >= 0) val = val.substring(0, hash).trim();
            }
            if (kl.equals("privatekey") && section.equals("iface")) hasPriv = true;
            if (kl.equals("publickey") && section.equals("peer")) hasPub = true;
            if (kl.equals("endpoint") && section.equals("peer")) hasEp = true;
            sb.append(k).append(" = ").append(val).append('\n');
        }
        if (!hasPriv || !hasPub || !hasEp) return null;
        return sb.toString();
    }

    /** Имя файла только из [A-Za-z0-9_.] — станет именем туннеля в AmneziaWG/WireGuard iOS. */
    public static String fileNameFor(String label, String raw, String[] codes,
                                    String[] ruNames, Set<String> used) {
        String code = null;
        Matcher m = CODE_COMMENT.matcher(raw == null ? "" : raw);
        if (m.find()) {
            String cand = m.group(1).toUpperCase(Locale.ROOT);
            for (String c : codes) {
                if (c.equals(cand)) {
                    code = c;
                    break;
                }
            }
        }
        if (code == null && label != null && ruNames != null) {
            for (int i = 0; i < ruNames.length && i < codes.length; i++) {
                if (label.endsWith(ruNames[i]) || label.contains(" " + ruNames[i] + " ")
                        || label.contains("· " + ruNames[i])) {
                    code = codes[i];
                    break;
                }
            }
        }
        String base = code != null ? "WARP_" + code : "WARP";
        String name = base + ".conf";
        int n = 2;
        while (used.contains(name)) {
            name = base + "_" + n + ".conf";
            n++;
        }
        used.add(name);
        return name;
    }

    /** Собирает ZIP из пар {label, raw}. Возвращает число записанных файлов. */
    public static int buildZip(List<String[]> entries, boolean keepMask, File outZip,
                              String[] codes, String[] ruNames) throws IOException {
        if (outZip.getParentFile() != null) outZip.getParentFile().mkdirs();
        Set<String> used = new HashSet<>();
        List<String> names = new ArrayList<>();
        List<String> bodies = new ArrayList<>();
        for (String[] e : entries) {
            if (e == null || e.length < 2) continue;
            String body = cleanConf(e[1], keepMask);
            if (body == null) continue;
            String fn = fileNameFor(e[0], e[1], codes, ruNames, used);
            names.add(fn);
            bodies.add(body);
        }
        if (names.isEmpty()) throw new IOException("нет валидных WARP конфигов для экспорта");
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outZip));
        try {
            for (int i = 0; i < names.size(); i++) {
                zos.putNextEntry(new ZipEntry(names.get(i)));
                zos.write(bodies.get(i).getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        } finally {
            zos.close();
        }
        return names.size();
    }
}
