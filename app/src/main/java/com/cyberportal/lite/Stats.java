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

    public static Uapi parseUapi(String text) {
        Uapi u = new Uapi();
        if (text == null) return u;
        for (String line : text.split("\n")) {
            String t = line.trim();
            int eq = t.indexOf('=');
            if (eq <= 0) continue;
            String k = t.substring(0, eq).trim();
            String v = t.substring(eq + 1).trim();
            try {
                switch (k) {
                    case "rx_bytes": u.rx += Long.parseLong(v); break;
                    case "tx_bytes": u.tx += Long.parseLong(v); break;
                    case "last_handshake_time_sec": u.handshakeSec = Long.parseLong(v); break;
                    case "last_handshake_time_nsec": u.handshakeNsec = Long.parseLong(v); break;
                    case "endpoint": u.endpoint = v; break;
                    default: break;
                }
            } catch (Throwable ignored) {
            }
        }
        return u;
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
