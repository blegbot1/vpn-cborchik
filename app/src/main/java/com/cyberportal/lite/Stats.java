package com.cyberportal.lite;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Форматирование скорости/пинга, разбор UAPI и сетевые замеры. */
public final class Stats {

    private Stats() {
    }

    public static String rate(long bytesPerSec) {
        if (bytesPerSec < 0) return "—";
        double v = bytesPerSec;
        if (v < 1024) return String.format(Locale.ROOT, "%d Б/с", (long) v);
        if (v < 1024 * 1024) return String.format(Locale.ROOT, "%.1f КБ/с", v / 1024);
        return String.format(Locale.ROOT, "%.1f МБ/с", v / (1024 * 1024));
    }

    public static String size(long bytes) {
        if (bytes < 0) return "—";
        double v = bytes;
        if (v < 1024) return v + " Б";
        if (v < 1024 * 1024) return String.format(Locale.ROOT, "%.1f КБ", v / 1024);
        if (v < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f МБ", v / (1024 * 1024));
        return String.format(Locale.ROOT, "%.2f ГБ", v / (1024d * 1024 * 1024));
    }

    public static String ping(long ms) {
        return ms < 0 ? "—" : ms + " мс";
    }

    /** строка для уведомления: ↓ скорость ↑ скорость · пинг */
    public static String line(long rx, long tx, long ping) {
        return "↓ " + rate(rx) + "   ↑ " + rate(tx) + (ping >= 0 ? "   пинг " + ping + " мс" : "");
    }

    /** вторая строка: всего принято/отправлено */
    public static String total(long rxTotal, long txTotal) {
        return "всего ↓ " + size(rxTotal) + "   ↑ " + size(txTotal);
    }

    /** Разобранный UAPI-ответ awgGetConfig. */
    public static final class Uapi {
        public long rx;
        public long tx;
        public long handshakeSec;
        public long handshakeNsec;
        public String endpoint = "";

        public boolean alive() {
            return handshakeSec > 0;
        }
    }

    /** Ручной разбор UAPI по индексам: без split/trim/substring на каждую строку. */
    public static Uapi parseUapi(String text) {
        Uapi u = new Uapi();
        if (text == null) return u;
        int len = text.length();
        int pos = 0;
        while (pos < len) {
            int end = text.indexOf('\n', pos);
            if (end < 0) end = len;
            int s = pos, e = end;
            while (s < e && text.charAt(s) <= ' ') s++;
            while (e > s && text.charAt(e - 1) <= ' ') e--;
            int eq = text.indexOf('=', s);
            if (eq > s && eq < e) {
                int ks = s, ke = eq;
                while (ks < ke && text.charAt(ks) <= ' ') ks++;
                while (ke > ks && text.charAt(ke - 1) <= ' ') ke--;
                int vs = eq + 1, ve = e;
                while (vs < ve && text.charAt(vs) <= ' ') vs++;
                while (ve > vs && text.charAt(ve - 1) <= ' ') ve--;
                if (region(text, ks, ke, "rx_bytes")) {
                    long v = parseLong(text, vs, ve);
                    if (v != Long.MIN_VALUE) u.rx += v;
                } else if (region(text, ks, ke, "tx_bytes")) {
                    long v = parseLong(text, vs, ve);
                    if (v != Long.MIN_VALUE) u.tx += v;
                } else if (region(text, ks, ke, "last_handshake_time_sec")) {
                    long v = parseLong(text, vs, ve);
                    if (v != Long.MIN_VALUE) u.handshakeSec = v;
                } else if (region(text, ks, ke, "last_handshake_time_nsec")) {
                    long v = parseLong(text, vs, ve);
                    if (v != Long.MIN_VALUE) u.handshakeNsec = v;
                } else if (region(text, ks, ke, "endpoint")) {
                    u.endpoint = text.substring(vs, ve);
                }
            }
            pos = end + 1;
        }
        return u;
    }

    /** Быстрое извлечение last_handshake_time_sec без разбора остальных полей. */
    public static long uapiHandshakeSec(String text) {
        if (text == null) return 0;
        int len = text.length();
        int pos = 0;
        while (pos < len) {
            int end = text.indexOf('\n', pos);
            if (end < 0) end = len;
            int s = pos;
            while (s < end && text.charAt(s) <= ' ') s++;
            if (end - s >= 24 && text.startsWith("last_handshake_time_sec=", s)) {
                int vs = s + 24;
                int ve = end;
                while (vs < ve && text.charAt(vs) <= ' ') vs++;
                while (ve > vs && text.charAt(ve - 1) <= ' ') ve--;
                long v = parseLong(text, vs, ve);
                return v == Long.MIN_VALUE ? 0 : v;
            }
            pos = end + 1;
        }
        return 0;
    }

    private static boolean region(String s, int start, int end, String key) {
        return end - start == key.length() && s.regionMatches(start, key, 0, key.length());
    }

    /** Десятичное число из среза строки; Long.MIN_VALUE — ошибка разбора. */
    private static long parseLong(String s, int start, int end) {
        if (start >= end) return Long.MIN_VALUE;
        int i = start;
        boolean neg = false;
        if (s.charAt(i) == '-') {
            neg = true;
            i++;
        }
        if (i >= end) return Long.MIN_VALUE;
        long v = 0;
        for (; i < end; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return Long.MIN_VALUE;
            v = v * 10 + (c - '0');
            if (v < 0) return Long.MIN_VALUE;
        }
        return neg ? -v : v;
    }

    /** TCP-замер до host:port напрямую (наше приложение исключено из VPN). */
    public static long pingTcp(String host, int port, int timeoutMs) {
        Socket s = new Socket();
        try {
            long t0 = System.nanoTime();
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            long t1 = System.nanoTime();
            return (t1 - t0) / 1_000_000L;
        } catch (Throwable t) {
            return -1;
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }

    /**
     * Замер задержки через локальный SOCKS5 (реальный путь через туннель).
     * Возвращает мс или -1.
     */
    public static long pingSocks(int socksPort, String host, int port, int timeoutMs) {
        if (socksPort <= 0) return -1;
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress("127.0.0.1", socksPort), timeoutMs);
            s.setSoTimeout(timeoutMs);
            s.setTcpNoDelay(true);
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();

            long t0 = System.nanoTime();
            out.write(new byte[]{5, 1, 0});
            out.flush();
            byte[] greet = new byte[2];
            readFully(in, greet, 2);
            if (greet[0] != 5 || greet[1] != 0) return -1;

            byte[] hb = host.getBytes(StandardCharsets.US_ASCII);
            ByteArrayOutputStream req = new ByteArrayOutputStream();
            req.write(5);
            req.write(1);
            req.write(0);
            req.write(3);
            req.write(hb.length);
            req.write(hb);
            req.write((port >> 8) & 0xff);
            req.write(port & 0xff);
            out.write(req.toByteArray());
            out.flush();

            byte[] head = new byte[4];
            readFully(in, head, 4);
            if (head[0] != 5 || head[1] != 0) return -1;
            int atyp = head[3];
            if (atyp == 1) {
                skip(in, 4 + 2);
            } else if (atyp == 4) {
                skip(in, 16 + 2);
            } else if (atyp == 3) {
                int len = in.read();
                if (len < 0) return -1;
                skip(in, len + 2);
            } else {
                return -1;
            }
            long t1 = System.nanoTime();
            return (t1 - t0) / 1_000_000L;
        } catch (Throwable t) {
            return -1;
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }

    private static void readFully(InputStream in, byte[] buf, int len) throws Exception {
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) throw new java.io.EOFException();
            off += n;
        }
    }

    private static void skip(InputStream in, int n) throws Exception {
        int left = n;
        while (left > 0) {
            long r = in.skip(left);
            if (r <= 0) {
                if (in.read() < 0) throw new java.io.EOFException();
                left--;
            } else {
                left -= (int) r;
            }
        }
    }
}
