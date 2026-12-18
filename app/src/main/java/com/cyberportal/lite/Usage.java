package com.cyberportal.lite;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Использование VPN: суммарный трафик и время в туннеле, секунды по часам
 * суток и по дням (календарь), самая долгая сессия, последний сервер.
 *
 * Хранилище — файл usage_snapshot.txt в filesDir: сервисы живут в отдельных
 * процессах (:warp/:engine), а бекон строит главный процесс, и SharedPreferences
 * между процессами не синхронизированы. Файл атомарно перезаписывается, поэтому
 * любой процесс может прочитать свежие значения. Накопление идёт в том процессе,
 * где поднят туннель (туннель всегда один), поэтому двойного счёта нет.
 * Ключи/формат совпадают с ПК (use_*), fill() отдаёт ur/ut/us/hh/cal/ld/sv.
 */
final class Usage {

    static final int KEEP_DAYS = 40;
    private static final long SAVE_GAP_MS = 30000L;
    private static final String PREFS = "cyberportal_lite";
    private static final String SAVE_PREFS = "usage";
    static final String SNAPSHOT_FILE = "usage_snapshot.txt";

    private static final Object LOCK = new Object();
    private static int[] HOURS = new int[24];          // секунды по часам суток
    private static final TreeMap<String, long[]> DAYS = new TreeMap<>(); // yyyyMMdd -> {sec, rx, tx}
    private static boolean loaded;
    private static boolean wasUp;
    private static long totRx, totTx, totSec, bestSec, curSec;
    private static long lastSave;
    private static long lastSnap;
    private static String lastSrv = "";

    private Usage() {
    }

    private static void load(Context c) {
        if (loaded) return;
        loaded = true;
        // приоритет — снимок с диска (он общий для процессов), prefs — для
        // обратной совместимости со старыми версиями
        File snap = new File(c.getFilesDir(), SNAPSHOT_FILE);
        if (snap.exists() && loadSnapshot(snap)) return;
        SharedPreferences p = c.getSharedPreferences(SAVE_PREFS, Context.MODE_PRIVATE);
        totRx = parseLong(p.getString("use_rx", null));
        totTx = parseLong(p.getString("use_tx", null));
        totSec = parseLong(p.getString("use_sec", null));
        bestSec = parseLong(p.getString("use_best", null));
        lastSrv = p.getString("use_srv", "");
        int[] h = parseHours(p.getString("use_hours", null));
        System.arraycopy(h, 0, HOURS, 0, Math.min(24, h.length));
        String days = p.getString("use_days", "");
        if (days != null && !days.isEmpty()) {
            for (String part : days.split(";")) parseDay(part, true);
            return;
        }
        // легаси: старые версии писали в общий prefs
        p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        totRx = parseLong(p.getString("use_rx", null));
        totTx = parseLong(p.getString("use_tx", null));
        totSec = parseLong(p.getString("use_sec", null));
        bestSec = parseLong(p.getString("use_best", null));
        lastSrv = p.getString("use_srv", "");
        h = parseHours(p.getString("use_hours", null));
        System.arraycopy(h, 0, HOURS, 0, Math.min(24, h.length));
        days = p.getString("use_days", "");
        if (days != null && !days.isEmpty()) {
            for (String part : days.split(";")) parseDay(part, true);
        }
    }

    private static long parseLong(String s) {
        if (s == null || s.isEmpty()) return 0L;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static int[] parseHours(String s) {
        int[] outv = new int[24];
        if (s == null || s.isEmpty()) return outv;
        String[] a = s.split(",");
        for (int i = 0; i < 24 && i < a.length; i++) {
            try {
                int v = Integer.parseInt(a[i].trim());
                if (v > 0) outv[i] = v;
            } catch (NumberFormatException ignored) {
            }
        }
        return outv;
    }

    /** "yyyyMMdd:sec:rx:tx" -> в DAYS; create=false — только прочитать/подлить максимум. */
    private static void parseDay(String part, boolean create) {
        if (part == null || part.length() < 9) return;
        String key = part.substring(0, 8);
        String[] a = part.substring(9).split(":");
        try {
            long sec = Long.parseLong(a[0]);
            long rx = a.length > 1 ? parseLong(a[1]) : 0L;
            long tx = a.length > 2 ? parseLong(a[2]) : 0L;
            if (sec < 0) sec = 0;
            long[] cur = DAYS.get(key);
            if (cur == null) {
                if (create) DAYS.put(key, new long[]{sec, rx, tx});
                return;
            }
            if (sec > cur[0]) cur[0] = sec;
            if (rx > cur[1]) cur[1] = rx;
            if (tx > cur[2]) cur[2] = tx;
        } catch (NumberFormatException ignored) {
        }
    }

    /** читаем снимок в память; true — файл был валидным. */
    private static boolean loadSnapshot(File f) {
        try {
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            String[] a = sb.toString().split("\\|", -1);
            if (a.length < 7) return false;
            totRx = parseLong(a[0]);
            totTx = parseLong(a[1]);
            totSec = parseLong(a[2]);
            bestSec = parseLong(a[3]);
            lastSrv = a[4];
            int[] h = parseHours(a[5]);
            System.arraycopy(h, 0, HOURS, 0, 24);
            for (String part : a[6].split(";")) parseDay(part, true);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** тик туннеля: дельта байтов и секунд с прошлого тика (поток монитора). */
    static void add(Context c, long rx, long tx, double sec) {
        if (rx < 0) rx = 0;
        if (tx < 0) tx = 0;
        if (sec < 0) sec = 0;
        if (rx == 0 && tx == 0 && sec < 0.01) return;
        synchronized (LOCK) {
            load(c);
            totRx += rx;
            totTx += tx;
            long s = Math.round(sec);
            totSec += s;
            curSec += s;
            if (curSec > bestSec) bestSec = curSec;
            Calendar cal = Calendar.getInstance();
            HOURS[cal.get(Calendar.HOUR_OF_DAY)] += (int) s;
            String key = String.format(Locale.US, "%04d%02d%02d",
                    cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH));
            long[] d = DAYS.get(key);
            if (d == null) {
                d = new long[]{0L, 0L, 0L};
                DAYS.put(key, d);
            }
            d[0] += s;
            d[1] += rx;
            d[2] += tx;
            // снимок пишем часто, чтобы главный процесс видел актуальные цифры
            long t = System.currentTimeMillis();
            if (t - lastSnap >= 5000L) {
                lastSnap = t;
                writeSnapshot(c);
            }
        }
    }

    /** новый туннель: перечитываем снимок с диска (другой процесс мог дописать),
     *  обнуляем текущую сессию, запоминаем сервер. */
    static void sessionStart(Context c, String srv) {
        synchronized (LOCK) {
            loaded = false;
            load(c);
            curSec = 0L;
            if (srv != null && !srv.isEmpty()) lastSrv = srv;
        }
    }

    /** следим за туннелем вверх/вниз: на остановке сбрасываем накопленное. */
    static void noteState(Context c, boolean up) {
        synchronized (LOCK) {
            if (wasUp && !up) save(c, true);
            wasUp = up;
        }
    }

    /** сброс в prefs и снимок (не чаще SAVE_GAP_MS, кроме force). */
    static void save(Context c, boolean force) {
        synchronized (LOCK) {
            load(c);
            long now = System.currentTimeMillis();
            if (!force && now - lastSave < SAVE_GAP_MS) return;
            lastSave = now;
            SharedPreferences p = c.getSharedPreferences(SAVE_PREFS, Context.MODE_PRIVATE);
            StringBuilder hb = hoursString();
            StringBuilder db = daysString();
            p.edit()
                    .putString("use_rx", String.valueOf(totRx))
                    .putString("use_tx", String.valueOf(totTx))
                    .putString("use_sec", String.valueOf(totSec))
                    .putString("use_best", String.valueOf(bestSec))
                    .putString("use_srv", lastSrv == null ? "" : lastSrv)
                    .putString("use_hours", hb.toString())
                    .putString("use_days", db.toString())
                    .apply();
            writeSnapshot(c);
        }
    }

    private static StringBuilder hoursString() {
        StringBuilder hb = new StringBuilder();
        for (int i = 0; i < 24; i++) {
            if (i > 0) hb.append(',');
            hb.append(HOURS[i]);
        }
        return hb;
    }

    private static StringBuilder daysString() {
        StringBuilder db = new StringBuilder();
        while (DAYS.size() > KEEP_DAYS) DAYS.remove(DAYS.firstKey());
        for (String key : DAYS.keySet()) {
            long[] d = DAYS.get(key);
            if (d[0] <= 0 && d[1] <= 0 && d[2] <= 0) continue;
            if (db.length() > 0) db.append(';');
            db.append(key).append(':').append(d[0]).append(':').append(d[1]).append(':').append(d[2]);
        }
        return db;
    }

    /** атомарная запись снимка для чтения из другого процесса (главного). */
    private static void writeSnapshot(Context c) {
        try {
            String body = totRx + "|" + totTx + "|" + totSec + "|" + bestSec + "|"
                    + (lastSrv == null ? "" : lastSrv) + "|" + hoursString() + "|" + daysString();
            File dir = c.getFilesDir();
            File f = new File(dir, SNAPSHOT_FILE);
            File tmp = new File(dir, SNAPSHOT_FILE + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(body.getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.close();
            if (!tmp.renameTo(f)) {
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(body.getBytes(StandardCharsets.UTF_8));
                fo.close();
                tmp.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    static void fill(Context c, JSONObject d) {
        synchronized (LOCK) {
            // читаем снимок с диска заново: бекон строит главный процесс, а
            // туннель живёт в другом процессе, и его память здесь не актуальна
            File snap = new File(c.getFilesDir(), SNAPSHOT_FILE);
            if (snap.exists() && loadSnapshot(snap)) {
                putUsage(d);
                return;
            }
            load(c);
            putUsage(d);
        }
    }

    private static void putUsage(JSONObject d) {
        try {
            d.put("ur", totRx);
            d.put("ut", totTx);
            d.put("us", totSec);
            d.put("ld", bestSec);
            d.put("sv", lastSrv == null ? "" : lastSrv);
            d.put("hh", hoursString().toString());
            d.put("cal", daysString().toString());
        } catch (Throwable ignored) {
        }
    }
}