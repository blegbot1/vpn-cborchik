package com.cyberportal.lite;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Лог в файл files/app.log: все статусы движка, ошибки и краши.
 * Файл сам подрезается, чтобы не разрастаться. В настройках есть кнопка
 * «СКОПИРОВАТЬ ЛОГ» — оттуда его можно отдать без adb.
 */
public final class AppLog {

    public static final String TAG = "CPLite";
    private static final long MAX_BYTES = 512L * 1024L;
    private static final SimpleDateFormat TS =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT);

    private static volatile File file;
    private static final Object lock = new Object();
    // один открытый поток на процесс: FileOutputStream на каждую строку
    // (open+fstat+close) — главный оверхед старого логгера
    private static FileOutputStream out;
    private static long outSize;
    private static boolean outInit;
    private static int writes;

    private AppLog() {
    }

    public static void init(Context ctx) {
        if (file != null || ctx == null) return;
        try {
            file = new File(ctx.getApplicationContext().getFilesDir(), "app.log");
        } catch (Throwable ignored) {
        }
    }

    public static File file() {
        return file;
    }

    private static void closeStream() {
        if (out != null) {
            try { out.close(); } catch (Throwable ignored) { }
            out = null;
        }
        outInit = false;
    }

    private static void openStream(File f) throws java.io.IOException {
        closeStream();
        FileOutputStream o = new FileOutputStream(f, true);
        out = o;
        outSize = f.length();
        outInit = true;
    }

    public static void clear() {
        File f = file;
        if (f == null) return;
        synchronized (lock) {
            try {
                closeStream();
                try (FileOutputStream o = new FileOutputStream(f, false)) {
                    o.write("--- log cleared ---\n".getBytes(StandardCharsets.UTF_8));
                }
                outSize = f.length();
            } catch (Throwable ignored) {
            }
        }
    }

    public static void i(String tag, String msg) {
        Log.i(tag, String.valueOf(msg));
        write("I", tag, msg, null);
    }

    public static void w(String tag, String msg) {
        Log.w(tag, String.valueOf(msg));
        write("W", tag, msg, null);
    }

    public static void e(String tag, String msg) {
        Log.e(tag, String.valueOf(msg));
        write("E", tag, msg, null);
    }

    public static void e(String tag, String msg, Throwable t) {
        Log.e(tag, String.valueOf(msg), t);
        write("E", tag, msg, t);
    }

    /** последние maxChars символов лога (для копирования на экране настроек) */
    public static String tail(int maxChars) {
        File f = file;
        if (f == null || !f.exists()) return "";
        synchronized (lock) {
            try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
                long len = raf.length();
                int n = (int) Math.min(len, Math.max(0, maxChars));
                if (n <= 0) return "";
                byte[] buf = new byte[n];
                raf.seek(len - n);
                raf.readFully(buf);
                return new String(buf, StandardCharsets.UTF_8);
            } catch (Throwable t) {
                return "";
            }
        }
    }

    private static void write(String level, String tag, String msg, Throwable t) {
        File f = file;
        if (f == null) return;
        StringBuilder sb = new StringBuilder(160);
        synchronized (TS) {
            sb.append(TS.format(new Date()));
        }
        sb.append(' ').append(level).append('/').append(tag).append(": ")
                .append(msg == null ? "" : msg).append('\n');
        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            sb.append(sw).append('\n');
        }
        String text = sb.toString();
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        synchronized (lock) {
            try {
                if (!outInit || out == null) openStream(f);
                out.write(bytes);
                outSize += bytes.length;
                // размер других процессов (:engine/:warp) виден только по stat:
                // проверяем его раз в 16 записей, а не на каждой строке
                if (outSize > MAX_BYTES || ((++writes & 15) == 0 && f.length() > MAX_BYTES)) {
                    closeStream();
                    trim(f);
                    openStream(f);
                }
            } catch (Throwable ignored) {
                closeStream();
            }
        }
        try {
            Telemetry.onLine(text);
        } catch (Throwable ignored) {
        }
    }

    private static void trim(File f) {
        try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
            long keep = Math.min(raf.length(), MAX_BYTES / 2);
            byte[] tail = new byte[(int) keep];
            raf.seek(raf.length() - keep);
            raf.readFully(tail);
            // начинаем с целой строки: иначе первая строка обрезана посреди
            // байта UTF-8 и лог-ридер видит битый символ
            int start = 0;
            while (start < tail.length && tail[start] != '\n') start++;
            if (start < tail.length) start++;
            raf.setLength(0);
            raf.seek(0);
            raf.write("--- log trimmed ---\n".getBytes(StandardCharsets.UTF_8));
            raf.write(tail, start, tail.length - start);
        } catch (Throwable ignored) {
        }
    }
}
