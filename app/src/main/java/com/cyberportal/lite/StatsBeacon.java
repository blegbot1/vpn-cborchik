package com.cyberportal.lite;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.telephony.TelephonyManager;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Шифрованный бекон статистики: JSON (внешний IP, гео, ОС, устройство,
 * сеть, версия, счётчики) запечатывается "CBT1" | IV(16) |
 * AES-256-CBC-PKCS7 | HMAC-SHA256[0..16] и уходит в ntfy.sh. Ключ выводится
 * из Telegram token+chat — снаружи только шифротекст. Неотправленное лежит
 * в files/stats_queue.txt до следующей сети/запуска.
 */
final class StatsBeacon {

    static final String COUNTERS_FILE = "stats_counters.txt";
    private static final String QUEUE_FILE = "stats_queue.txt";
    private static final String PREFS = "cyberportal_lite";
    private static final String TOPIC = "cborchik_t_7d3b91c5a2e84f60";
    private static final String ENDPOINT = "https://ntfy.sh/" + TOPIC;
    private static final long GEO_TTL_MS = 6L * 3600L * 1000L;
    private static final long GEO_RETRY_MS = 120000L;
    private static final long RETRY_MS = 25000L;
    private static final int MAX_QUEUE = 20;
    private static final int MAX_HTTP = 32768;

    private static final Object LOCK = new Object();
    private static final ArrayDeque<String> QUEUE = new ArrayDeque<>();
    private static Context ctx;
    private static volatile boolean started;
    private static boolean dirty;
    private static long geoRetryAt;
    private static long nextFlush;
    private static boolean geoRetryPending;
    private static String lastGeoKey = "";

    private StatsBeacon() {
    }

    /** запускается только в главном процессе (Telemetry.init). */
    static void init(Context c) {
        if (c == null) return;
        synchronized (LOCK) {
            if (started) return;
            ctx = c.getApplicationContext();
            loadQueue();
            started = true;
        }
        Thread t = new Thread(StatsBeacon::loop, "stats-beacon");
        t.setDaemon(true);
        t.start();
    }

    static void trigger() {
        synchronized (LOCK) {
            if (!started) return;
            dirty = true;
            LOCK.notifyAll();
        }
    }

    private static void loop() {
        while (true) {
            boolean fire;
            boolean manual;
            synchronized (LOCK) {
                long now = System.currentTimeMillis();
                boolean geoDue = geoRetryPending && geoRetryAt > 0 && now >= geoRetryAt;
                if (!dirty && !geoDue) {
                    long wait = 60000L;
                    if (!QUEUE.isEmpty()) {
                        long until = nextFlush > now ? nextFlush - now : 1L;
                        if (until < wait) wait = until;
                    }
                    try {
                        LOCK.wait(Math.max(1L, wait));
                    } catch (InterruptedException e) {
                        return;
                    }
                    continue;
                }
                fire = dirty || geoDue;
                manual = dirty;
                if (fire) {
                    dirty = false;
                    geoRetryPending = false;
                    geoRetryAt = 0;
                }
            }
            try {
                if (!Secrets.available()) {
                    sleep(30000L);
                    continue;
                }
                if (fire) {
                    String sealed = buildSealed();
                    if (sealed != null) {
                        String gk = geoKey();
                        if (manual || !gk.equals(lastGeoKey)) {
                            lastGeoKey = gk;
                            enqueue(sealed);
                            nextFlush = 0;
                        }
                    }
                }
                if (!QUEUE.isEmpty() && System.currentTimeMillis() >= nextFlush) flushQueue();
            } catch (Throwable t) {
                sleep(3000L);
            }
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private static String buildSealed() {
        Context c = ctx;
        if (c == null || !Secrets.available()) return null;
        String token = Secrets.token();
        String chat = Secrets.chat();
        if (token == null || token.isEmpty() || chat == null || chat.isEmpty()) return null;
        refreshGeoIfNeeded(c);
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            JSONObject d = new JSONObject();
            d.put("v", 1);
            d.put("p", "and");
            d.put("id", Telemetry.installId());
            d.put("nm", Telemetry.userName());
            String ver = "?";
            try {
                ver = BuildConfig.VERSION_NAME;
            } catch (Throwable ignored) {
            }
            d.put("av", ver);
            d.put("os", "Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
            String dev = (Build.MANUFACTURER + " " + Build.MODEL).trim();
            if (Build.DEVICE != null && !Build.DEVICE.isEmpty()) dev += " (" + Build.DEVICE + ")";
            d.put("dv", dev);
            String ln = "";
            try {
                ln = Locale.getDefault().toLanguageTag();
            } catch (Throwable ignored) {
            }
            d.put("ln", ln);
            d.put("ip", p.getString("stat_ip", ""));
            d.put("ct", p.getString("stat_ct", ""));
            d.put("ci", p.getString("stat_ci", ""));
            d.put("isp", p.getString("stat_isp", ""));
            String[] lip = new String[1];
            String[] net = new String[1];
            localNet(c, lip, net);
            d.put("li", lip[0]);
            d.put("nt", net[0]);
            d.put("op", operator(c));
            Usage.fill(c, d);
            d.put("r", countEvents(c, 'r'));
            d.put("c", countEvents(c, 'c'));
            d.put("e", countEvents(c, 'e'));
            d.put("ts", System.currentTimeMillis() / 1000L);
            return seal(d.toString(), token, chat);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------- сбор сведений ----------

    private static String geoKey() {
        Context c = ctx;
        if (c == null) return "";
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getString("stat_ip", "") + "|" + p.getString("stat_ct", "") + "|"
                + p.getString("stat_ci", "") + "|" + p.getString("stat_isp", "");
    }

    private static void refreshGeoIfNeeded(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        boolean fresh = p.getString("stat_ip", "").length() > 0
                && p.getString("stat_ct", "").length() > 0
                && now - p.getLong("stat_geo_ts", 0L) < GEO_TTL_MS;
        if (fresh) return;
        boolean ok = false;
        try {
            String body = httpGet("https://ipwho.is/", 7000);
            if (body != null && !body.isEmpty()) {
                JSONObject root = new JSONObject(body);
                if (root.optBoolean("success", false)) {
                    String ip = clean(root.optString("ip", ""));
                    if (!ip.isEmpty()) {
                        String isp = "";
                        JSONObject conn = root.optJSONObject("connection");
                        if (conn != null) {
                            isp = conn.optString("isp", "");
                            if (isp.isEmpty()) isp = conn.optString("org", "");
                        }
                        saveGeo(p, ip, root.optString("country", ""), root.optString("city", ""), isp, now);
                        ok = true;
                    }
                }
            }
            if (!ok) {
                String body2 = httpGet("https://ifconfig.co/json", 7000);
                if (body2 != null && !body2.isEmpty()) {
                    JSONObject root = new JSONObject(body2);
                    String ip = clean(root.optString("ip", ""));
                    if (!ip.isEmpty()) {
                        String isp = root.optString("asn_org", "");
                        if (isp.isEmpty()) isp = root.optString("asn", "");
                        saveGeo(p, ip, root.optString("country", ""), root.optString("city", ""), isp, now);
                        ok = true;
                    }
                }
            }
            if (!ok) {
                String fb = httpGet("https://api.ipify.org?format=json", 4000);
                if (fb != null && !fb.isEmpty()) {
                    JSONObject root = new JSONObject(fb);
                    String ip = clean(root.optString("ip", ""));
                    if (!ip.isEmpty()) {
                        saveGeo(p, ip, p.getString("stat_ct", ""), p.getString("stat_ci", ""),
                                p.getString("stat_isp", ""), now);
                        ok = true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (!ok) {
            synchronized (LOCK) {
                geoRetryPending = true;
                geoRetryAt = System.currentTimeMillis() + GEO_RETRY_MS;
            }
        }
    }

    private static void saveGeo(SharedPreferences p, String ip, String ct, String ci, String isp, long now) {
        p.edit()
                .putString("stat_ip", clean(ip))
                .putString("stat_ct", clean(ct))
                .putString("stat_ci", clean(ci))
                .putString("stat_isp", clean(isp))
                .putLong("stat_geo_ts", now)
                .apply();
    }

    private static String clean(String s) {
        if (s == null) return "";
        s = s.replace('\r', ' ').replace('\n', ' ').trim();
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    private static String httpGet(String url, int timeoutMs) {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", "vpn-cborchik/" + versionName());
            int code = c.getResponseCode();
            if (code != 200) return null;
            in = c.getInputStream();
            byte[] data = readLimited(in, MAX_HTTP);
            return data == null ? null : new String(data, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        } finally {
            close(in);
            if (c != null) c.disconnect();
        }
    }

    private static byte[] readLimited(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[2048];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > max) return null;
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String versionName() {
        try {
            return BuildConfig.VERSION_NAME;
        } catch (Throwable t) {
            return "?";
        }
    }

    private static void localNet(Context c, String[] ip, String[] net) {
        ip[0] = "";
        net[0] = "";
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                String mobile = "";
                Network[] nets = cm.getAllNetworks();
                if (nets != null) {
                    for (Network n : nets) {
                        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                        if (caps == null) continue;
                        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                            net[0] = "Wi-Fi";
                            break;
                        }
                        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                            net[0] = "Ethernet";
                            break;
                        }
                        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && mobile.isEmpty()) {
                            mobile = "Mobile";
                        }
                    }
                }
                if (net[0].isEmpty() && !mobile.isEmpty()) net[0] = mobile;
            }
        } catch (Throwable ignored) {
        }
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            if (en == null) return;
            for (NetworkInterface ni : Collections.list(en)) {
                if (ni == null || !ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.ROOT);
                if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("wg")
                        || name.startsWith("awg") || name.startsWith("lo")) {
                    continue;
                }
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        String s = a.getHostAddress();
                        if (s != null && !s.startsWith("169.254.")) {
                            ip[0] = s;
                            return;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String operator(Context c) {
        try {
            TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null) return "";
            String op = tm.getNetworkOperatorName();
            return clean(op == null ? "" : op);
        } catch (Throwable t) {
            return "";
        }
    }

    /** счётчики в append-файле: пишут любые процессы (main/:engine/:warp), тут только чтение. */
    static int countEvents(Context c, char code) {
        FileInputStream in = null;
        try {
            File f = new File(c.getFilesDir(), COUNTERS_FILE);
            if (!f.exists()) return 0;
            in = new FileInputStream(f);
            byte[] buf = new byte[4096];
            int n;
            int count = 0;
            int first = -1;
            int len = 0;
            while ((n = in.read(buf, 0, buf.length)) > 0) {
                for (int i = 0; i < n; i++) {
                    byte b = buf[i];
                    if (b == '\n') {
                        if (len == 1 && first == code) count++;
                        len = 0;
                        first = -1;
                    } else if (len == 0) {
                        first = b & 0xFF;
                        len = 1;
                    } else {
                        len++;
                    }
                }
            }
            return count;
        } catch (Throwable t) {
            return 0;
        } finally {
            close(in);
        }
    }

    // ---------- шифрование ----------

    private static String seal(String json, String token, String chat) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] master = md.digest(("cborchik-telemetry-v1\n" + token + "\n" + chat)
                .getBytes(StandardCharsets.UTF_8));
        byte[] encKey = derive(master, (byte) 1);
        byte[] macKey = derive(master, (byte) 2);
        byte[] iv = new byte[16];
        new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encKey, "AES"), new IvParameterSpec(iv));
        byte[] ct = cipher.doFinal(json.getBytes(StandardCharsets.UTF_8));
        byte[] body = new byte[4 + 16 + ct.length];
        System.arraycopy("CBT1".getBytes(StandardCharsets.US_ASCII), 0, body, 0, 4);
        System.arraycopy(iv, 0, body, 4, 16);
        System.arraycopy(ct, 0, body, 20, ct.length);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(macKey, "HmacSHA256"));
        byte[] tag = mac.doFinal(body);
        byte[] blob = new byte[body.length + 16];
        System.arraycopy(body, 0, blob, 0, body.length);
        System.arraycopy(tag, 0, blob, body.length, 16);
        return Base64.encodeToString(blob, Base64.NO_WRAP);
    }

    private static byte[] derive(byte[] master, byte label) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(master);
        md.update(label);
        return md.digest();
    }

    // ---------- транспорт ntfy.sh + очередь ----------

    private static boolean publish(String sealed) {
        HttpURLConnection c = null;
        try {
            byte[] body = sealed.getBytes(StandardCharsets.US_ASCII);
            c = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            c.setRequestProperty("User-Agent", "vpn-cborchik/" + versionName());
            c.setFixedLengthStreamingMode(body.length);
            OutputStream out = c.getOutputStream();
            out.write(body);
            out.flush();
            out.close();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                readLimited(in, 4096);
                in.close();
            }
            return code == 200;
        } catch (Throwable t) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static File queueFile() {
        return new File(ctx.getFilesDir(), QUEUE_FILE);
    }

    private static void loadQueue() {
        FileInputStream in = null;
        try {
            in = new FileInputStream(queueFile());
            byte[] data = readLimited(in, 256 * 1024);
            if (data != null) {
                String text = new String(data, StandardCharsets.UTF_8);
                for (String line : text.split("\n")) {
                    String t = line.trim();
                    if (!t.isEmpty()) QUEUE.addLast(t);
                }
            }
            while (QUEUE.size() > MAX_QUEUE) QUEUE.pollFirst();
        } catch (Throwable ignored) {
        } finally {
            close(in);
        }
    }

    private static void saveQueue() {
        if (ctx == null) return;
        File dst = queueFile();
        File tmp = new File(dst.getParentFile(), dst.getName() + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            for (String s : QUEUE) {
                out.write(s.getBytes(StandardCharsets.US_ASCII));
                out.write('\n');
            }
            out.getFD().sync();
            out.close();
            out = null;
            if (!tmp.renameTo(dst)) {
                if (dst.exists() && !dst.delete()) throw new IOException("queue rename");
                if (!tmp.renameTo(dst)) throw new IOException("queue rename");
            }
        } catch (Throwable ignored) {
        } finally {
            close(out);
            if (tmp.exists()) tmp.delete();
        }
    }

    private static void enqueue(String sealed) {
        synchronized (LOCK) {
            while (QUEUE.size() >= MAX_QUEUE) QUEUE.pollFirst();
            QUEUE.addLast(sealed);
            saveQueue();
        }
    }

    private static void flushQueue() {
        while (true) {
            String head;
            synchronized (LOCK) {
                head = QUEUE.peekFirst();
            }
            if (head == null) {
                nextFlush = 0;
                return;
            }
            if (!publish(head)) {
                nextFlush = System.currentTimeMillis() + RETRY_MS;
                return;
            }
            synchronized (LOCK) {
                QUEUE.pollFirst();
                saveQueue();
            }
            nextFlush = 0;
        }
    }

    private static void close(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }
}
