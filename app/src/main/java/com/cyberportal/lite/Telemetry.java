package com.cyberportal.lite;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Логи в Telegram: старт приложения, ошибки из AppLog и необработанные
 * исключения. Очередь лежит в files/tg_queue.txt, поэтому сообщение не
 * теряется, если сети нет или провайдер режет Telegram: оно уйдёт при
 * следующем запуске или после подключения VPN.
 * PrivateKey/PresharedKey/пароли перед отправкой маскируются.
 */
public final class Telemetry {

    private static final String PREFS = "cyberportal_lite";
    /** адрес api.telegram.org, зафиксированный в обход локального DNS:
     *  резолвер провайдера отдаёт заблокированные адреса (149.154.166.110). */
    private static final String TELEGRAM_PINNED = "149.154.167.220";
    private static final String QUEUE_FILE = "tg_queue.txt";
    private static final int MAX_QUEUE = 40;
    private static final long GAP_MS = 1200;
    private static final long RETRY_MS = 20000;
    private static final long ERROR_COOLDOWN_MS = 20000;

    private static final Object LOCK = new Object();
    private static final ArrayDeque<String> QUEUE = new ArrayDeque<>();
    private static volatile String queueName = QUEUE_FILE;

    private static volatile boolean started;
    private static volatile boolean enabled;
    private static volatile boolean noSecretLogged;
    private static volatile boolean mainProc;
    private static volatile long lastError;
    private static volatile boolean posted;
    private static volatile int fails;
    private static volatile int proxyPort = -1;
    private static Context ctx;

    private Telemetry() {
    }

    public static void init(Context c) {
        if (c == null) return;
        ctx = c.getApplicationContext();
        String proc = processName(ctx);
        mainProc = proc.equals(ctx.getPackageName());
        if (!Secrets.available()) {
            if (mainProc && !noSecretLogged) {
                noSecretLogged = true;
                AppLog.i("CPLite/Tg", "секрет не вшит — логи в Telegram выключены");
            }
            return;
        }
        synchronized (LOCK) {
            if (started) return;
            if (!mainProc) {
                int i = proc.indexOf(':');
                String suffix = i >= 0 ? proc.substring(i + 1) : "x";
                queueName = "tg_queue_" + suffix.replaceAll("[^a-z0-9]", "") + ".txt";
            }
            enabled = true;
            started = true;
            loadQueue();
        }
        if (mainProc) StatsBeacon.init(ctx);
        Thread t = new Thread(Telemetry::loop, "tg-logs");
        t.setDaemon(true);
        t.start();
    }

    /** сервисы живут в отдельных процессах (:engine, :warp) — у каждого своя очередь. */
    private static String processName(Context c) {
        try {
            java.io.FileInputStream in = new java.io.FileInputStream("/proc/self/cmdline");
            byte[] b = new byte[128];
            int n = in.read(b);
            in.close();
            if (n > 0) {
                int end = 0;
                while (end < n && b[end] != 0) end++;
                if (end > 0) return new String(b, 0, end, StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
        }
        return c.getPackageName();
    }

    public static boolean isMain() {
        return mainProc;
    }

    /** socks-порт движка: через него логи уходят даже там, где Telegram режет провайдер. */
    public static void setProxyPort(int port) {
        proxyPort = port;
    }

    public static boolean hasName() {
        if (ctx == null) return false;
        String n = prefs().getString("user_name", "");
        return n != null && !n.trim().isEmpty();
    }

    public static void setUserName(String n) {
        if (ctx == null) return;
        String v = n == null ? "" : n.trim();
        if (v.isEmpty()) v = "гость";
        if (v.length() > 40) v = v.substring(0, 40);
        prefs().edit().putString("user_name", v).apply();
    }

    public static String userName() {
        if (ctx == null) return "гость";
        String n = prefs().getString("user_name", "");
        return n == null || n.trim().isEmpty() ? "гость" : n.trim();
    }

    private static SharedPreferences prefs() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** короткий id установки: отличать устройства с одинаковым именем. */
    public static String installId() {
        if (ctx == null) return "?";
        SharedPreferences p = prefs();
        String id = p.getString("install_id", "");
        if (id == null || id.isEmpty()) {
            id = UUID.randomUUID().toString().replace("-", "");
            if (id.length() > 8) id = id.substring(0, 8);
            p.edit().putString("install_id", id).apply();
        }
        return id;
    }

    public static String header() {
        String ver = "?";
        try {
            ver = BuildConfig.VERSION_NAME;
        } catch (Throwable ignored) {
        }
        return "📱 Android " + Build.VERSION.RELEASE + " · "
                + Build.MANUFACTURER + " " + Build.MODEL
                + " · v" + ver + " · id " + installId();
    }

    /** сообщение при каждом запуске приложения (только главный процесс). */
    public static void appStart() {
        if (!mainProc) return;
        bump('r');
        send("🚀 " + userName() + " · " + header() + "\nзапуск " + stamp());
        StatsBeacon.trigger();
    }

    /** туннель поднят: счётчик подключений + свежий бекон статистики. */
    public static void connected() {
        if (ctx == null) return;
        bump('c');
        if (mainProc) StatsBeacon.trigger();
    }

    /** счётчик в append-файле: безопасно писать из любого процесса (:engine/:warp). */
    private static void bump(char code) {
        if (ctx == null) return;
        synchronized (Telemetry.class) {
            FileOutputStream out = null;
            try {
                out = new FileOutputStream(new File(ctx.getFilesDir(), StatsBeacon.COUNTERS_FILE), true);
                out.write(code);
                out.write('\n');
            } catch (Throwable ignored) {
            } finally {
                close(out);
            }
        }
    }

    /** хук из AppLog: строки с ошибкой уходят вместе с хвостом лога. */
    public static void onLine(String line) {
        if (!started || line == null) return;
        String low = line.toLowerCase(Locale.ROOT);
        boolean bad = low.contains("ошибк") || low.contains("не удалось")
                || low.contains("exception") || low.contains("таймаут")
                || low.contains("timeout") || low.contains("fail")
                || low.contains("crash") || low.contains(" error");
        if (!bad) return;
        if (low.contains("cplite/crash")) return; // краш уходит отдельным сообщением
        if (low.contains("cplite/tg")) return;    // сам канал отправки не логируем
        long now = System.currentTimeMillis();
        if (now - lastError < ERROR_COOLDOWN_MS) return;
        lastError = now;
        String tail = AppLog.tail(2200);
        bump('e');
        send("⚠️ " + userName() + " · " + header() + "\n"
                + "ошибка: " + line.trim() + "\n\n" + clip(tail, 2600));
        if (mainProc) StatsBeacon.trigger();
    }

    /** необработанное исключение: стек + хвост лога. */
    public static void crash(Throwable ex) {
        StringBuilder sb = new StringBuilder();
        sb.append("💥 ").append(userName()).append(" · ").append(header()).append('\n');
        sb.append("падение: ").append(ex == null ? "?" : ex.toString()).append('\n');
        if (ex != null) {
            java.io.StringWriter sw = new java.io.StringWriter();
            ex.printStackTrace(new java.io.PrintWriter(sw));
            sb.append(clip(sw.toString(), 1200)).append('\n');
        }
        sb.append('\n').append(clip(AppLog.tail(2000), 1600));
        send(sb.toString());
    }

    /** подождать, пока очередь уйдёт (для краша: процесс скоро умрёт). */
    public static void flush(long maxMs) {
        long end = System.currentTimeMillis() + maxMs;
        while (System.currentTimeMillis() < end) {
            synchronized (LOCK) {
                if (QUEUE.isEmpty()) return;
                try {
                    LOCK.wait(100);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    private static void send(String text) {
        if (!enabled || ctx == null || text == null || text.trim().isEmpty()) return;
        String clean = clip(sanitize(text), 3600);
        synchronized (LOCK) {
            while (QUEUE.size() >= MAX_QUEUE) QUEUE.pollFirst();
            QUEUE.addLast(clean);
            saveQueue();
            LOCK.notifyAll();
        }
    }

    private static void loop() {
        while (true) {
            String text;
            synchronized (LOCK) {
                text = QUEUE.peekFirst();
                if (text == null) {
                    try {
                        LOCK.wait(RETRY_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    continue;
                }
            }
            try {
                post(text);
                synchronized (LOCK) {
                    // снимаем именно отправленное: пока шёл post(), send() при
                    // переполнении мог выкинуть голову — pollFirst() тогда снял бы
                    // следующее неотправленное сообщение
                    if (!QUEUE.isEmpty() && text.equals(QUEUE.peekFirst())) QUEUE.pollFirst();
                    saveQueue();
                }
                sleep(GAP_MS);
            } catch (Throwable e) {
                if (fails < 3) {
                    fails++;
                    AppLog.w("CPLite/Tg", "сбой отправки: " + e);
                }
                sleep(RETRY_MS);
            }
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private static void post(String text) throws Exception {
        String token = Secrets.token();
        String chat = Secrets.chat();
        // не «return»: иначе loop() сочтёт сообщение доставленным и удалит его
        if (token == null || token.isEmpty() || chat == null || chat.isEmpty()) {
            throw new IOException("telegram не настроен");
        }
        String body = "chat_id=" + URLEncoder.encode(chat, "UTF-8")
                + "&disable_web_page_preview=true"
                + "&text=" + URLEncoder.encode(text, "UTF-8");
        int p = proxyPort;
        int code;
        if (p > 0) {
            try {
                code = postSocks(p, token, body);
            } catch (Throwable e) {
                code = postDirect(token, body);
            }
        } else {
            code = postDirect(token, body);
        }
        // 200 — доставлено; 4xx (кроме 429) — Telegram отверг само сообщение,
        // повтор не поможет, пропускаем; 429/5xx/обрыв — ретраим из очереди.
        if (code == 200) {
            if (!posted) {
                posted = true;
                AppLog.i("CPLite/Tg", "логи уходят разработчику, код " + code);
            }
            return;
        }
        if (code >= 400 && code < 500 && code != 429) {
            AppLog.w("CPLite/Tg", "telegram отклонил сообщение (код " + code + ") — пропускаю");
            return;
        }
        throw new IOException("telegram http " + code);
    }

    private static int postDirect(String token, String body) throws Exception {
        // сначала зафиксированный IP: локальный DNS может отдать заблокированный
        try {
            return postPinned(token, body);
        } catch (Throwable ignored) {
        }
        URL url = new URL("https://api.telegram.org/bot" + token + "/sendMessage");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        try {
            OutputStream out = c.getOutputStream();
            out.write(body.getBytes(StandardCharsets.UTF_8));
            out.close();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                byte[] buf = new byte[512];
                while (in.read(buf) > 0) { /* drain */ }
                in.close();
            }
            return code;
        } finally {
            c.disconnect();
        }
    }

    /** POST через локальный socks движка: TLS + минимальный HTTP/1.1. */
    private static int postSocks(int port, String token, String body) throws Exception {
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress("127.0.0.1", port), 8000);
            raw.setSoTimeout(15000);
            InputStream in = raw.getInputStream();
            OutputStream out = raw.getOutputStream();

            out.write(new byte[]{5, 1, 0});
            out.flush();
            byte[] hello = new byte[2];
            readFully(in, hello);
            if (hello[0] != 5 || hello[1] != 0) throw new IOException("socks auth");

            byte[] host = "api.telegram.org".getBytes(StandardCharsets.US_ASCII);
            byte[] req = new byte[7 + host.length];
            req[0] = 5;
            req[1] = 1;
            req[2] = 0;
            req[3] = 3;
            req[4] = (byte) host.length;
            System.arraycopy(host, 0, req, 5, host.length);
            req[5 + host.length] = 1;
            req[6 + host.length] = (byte) 0xBB;
            out.write(req);
            out.flush();

            byte[] rep = new byte[4];
            readFully(in, rep);
            if (rep[1] != 0) throw new IOException("socks code " + rep[1]);
            int len = rep[3] == 1 ? 4 : rep[3] == 4 ? 16 : (in.read() & 0xFF);
            skipFully(in, len + 2);

            SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(raw, "api.telegram.org", 443, true);
            ssl.setSoTimeout(15000);
            enableHostnameVerification(ssl);
            try {
                ssl.startHandshake();
                return postHttp(ssl, token, body);
            } finally {
                try {
                    ssl.close();
                } catch (Throwable ignored) {
                }
            }
        } finally {
            try {
                raw.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Сырой SSLSocket на Android не проверяет имя хоста в сертификате, пока
     *  не включён endpoint identification (HttpsURLConnection делает это сам).
     *  Без него любой доверенный сертификат с другим CN пускал MITM к токену бота. */
    private static void enableHostnameVerification(SSLSocket ssl) {
        javax.net.ssl.SSLParameters p = ssl.getSSLParameters();
        p.setEndpointIdentificationAlgorithm("HTTPS");
        ssl.setSSLParameters(p);
    }

    /** Отправка готового TLS-сокета: общий код для socks и pinned-пути. */
    private static int postHttp(SSLSocket ssl, String token, String body) throws Exception {
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        String head = "POST /bot" + token + "/sendMessage HTTP/1.1\r\n"
                + "Host: api.telegram.org\r\n"
                + "Content-Type: application/x-www-form-urlencoded; charset=UTF-8\r\n"
                + "Content-Length: " + payload.length + "\r\n"
                + "Connection: close\r\n\r\n";
        OutputStream so = ssl.getOutputStream();
        so.write(head.getBytes(StandardCharsets.US_ASCII));
        so.write(payload);
        so.flush();
        BufferedReader r = new BufferedReader(new java.io.InputStreamReader(
                ssl.getInputStream(), StandardCharsets.ISO_8859_1));
        String status = r.readLine();
        if (status == null) throw new IOException("пустой ответ");
        int sp = status.indexOf(' ');
        if (sp < 0) throw new IOException("кривой ответ: " + status);
        return Integer.parseInt(status.substring(sp + 1, sp + 4));
    }

    /** Прямое соединение с зафиксированным IP, но TLS/SNI и проверка сертификата
     *  по api.telegram.org — подмены не проходят. */
    private static int postPinned(String token, String body) throws Exception {
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(TELEGRAM_PINNED, 443), 6000);
            raw.setSoTimeout(12000);
            SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(raw, "api.telegram.org", 443, true);
            ssl.setSoTimeout(12000);
            enableHostnameVerification(ssl);
            try {
                ssl.startHandshake();
                return postHttp(ssl, token, body);
            } finally {
                try {
                    ssl.close();
                } catch (Throwable ignored) {
                }
            }
        } finally {
            try {
                raw.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int n = in.read(buf, off, buf.length - off);
            if (n < 0) throw new IOException("socks eof");
            off += n;
        }
    }

    private static void skipFully(InputStream in, int n) throws IOException {
        byte[] buf = new byte[64];
        while (n > 0) {
            int r = in.read(buf, 0, Math.min(buf.length, n));
            if (r < 0) throw new IOException("socks eof");
            n -= r;
        }
    }

    private static File queueFile() {
        return new File(ctx.getFilesDir(), queueName);
    }

    private static void loadQueue() {
        if (ctx == null) return;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(queueFile()), StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.trim().isEmpty()) continue;
                try {
                    QUEUE.addLast(new String(Base64.decode(line, Base64.NO_WRAP),
                            StandardCharsets.UTF_8));
                } catch (Throwable ignored) {
                }
            }
            while (QUEUE.size() > MAX_QUEUE) QUEUE.pollFirst();
        } catch (Throwable ignored) {
        } finally {
            close(r);
        }
    }

    private static void saveQueue() {
        if (ctx == null) return;
        File dst = queueFile();
        File tmp = new File(dst.getParentFile(), dst.getName() + ".tmp");
        FileOutputStream out = null;
        try {
            // атомарно: пишем во временный файл и подменяем, иначе обрыв записи
            // оставляет обрезанный файл и вся очередь логов теряется
            out = new FileOutputStream(tmp);
            for (String s : QUEUE) {
                byte[] enc = Base64.encode(s.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                out.write(enc);
                out.write('\n');
            }
            out.getFD().sync();
            out.close();
            out = null;
            if (!tmp.renameTo(dst)) {
                if (dst.exists() && !dst.delete()) throw new IOException("не удалил старую очередь");
                if (!tmp.renameTo(dst)) throw new IOException("не переименовал очередь");
            }
        } catch (Throwable ignored) {
        } finally {
            close(out);
            if (tmp.exists()) tmp.delete();
        }
    }

    private static void close(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) {
        }
    }

    /** не даём утечь ключам WARP/WireGuard, токенам и паролям в чужой чат. */
    private static String sanitize(String s) {
        if (s == null) return "";
        String out = s.replaceAll(
                "(?i)\\b(private[\\s_-]*key|preshared[\\s_-]*key|pre[\\s_-]*shared[\\s_-]*key"
                        + "|public[\\s_-]*key|password|passwd|pwd|token|secret|api[\\s_-]*key"
                        + "|auth(?:orization)?|cookie|reserved)\\b\\s*[=:]\\s*\\S+",
                "$1=***");
        out = out.replaceAll("(?i)\\b(Bearer|bot)\\s+[A-Za-z0-9._~+/=-]{8,}", "$1 ***");
        out = out.replaceAll("bot\\d+:[A-Za-z0-9_-]{15,}", "bot***");
        // ключи WireGuard — base64 из 43–44 символов
        out = out.replaceAll("(?<![A-Za-z0-9+/])[A-Za-z0-9+/]{43,}={0,2}(?![A-Za-z0-9+/=])", "***");
        return out;
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(s.length() - max);
    }

    private static String stamp() {
        return new SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(new Date());
    }
}
