package com.cyberportal.lite;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Автообновление с GitHub: берёт последний релиз репозитория vpn-cborchik,
 * качает apk-ассет в cache и отдаёт его установщику через {@link ApkProvider}.
 */
public final class UpdateManager {

    private static final String TAG = "CPLite/Update";
    private static final String API =
            "https://api.github.com/repos/blegbot1/vpn-cborchik/releases/latest";
    private static final String PREFS = "cyberportal_lite";
    private static final String KEY_LAST = "update_last_check";
    private static final String KEY_CACHED = "update_cached_tag";
    /** авто-проверка не чаще раза в 6 часов. */
    private static final long AUTO_EVERY_MS = 6L * 60L * 60L * 1000L;
    /** меньше этого — точно не apk, а страница ошибки. */
    private static final long MIN_APK = 64L * 1024L;
    /** больше этого apk качать не будем: защита от подмены ссылки/диска. */
    private static final long MAX_APK = 200L * 1024L * 1024L;

    private static final int VERIFY_OK = 0;
    private static final int VERIFY_PACKAGE = 1;
    private static final int VERIFY_SIGNATURE = 2;
    private static final int VERIFY_UNKNOWN = 3;

    public static final class Result {
        public String status = "";
        public String version = "";
        public String downloadUrl = "";
        public boolean update = false;
        public boolean ready = false;
        /** apk скачан, но подпись не совпала с установленной — нужна переустановка. */
        public boolean mismatch = false;
    }

    public interface Cb {
        void onResult(Result r);
    }

    private UpdateManager() {
    }

    public static File apkFile(Context ctx) {
        return new File(ctx.getCacheDir(), "update.apk");
    }

    public static Uri apkUri(Context ctx) {
        return Uri.parse("content://" + ApkProvider.AUTHORITY + "/update.apk");
    }

    /** Одна проверка/докачка на процесс: второй экран/поток не должен открывать
     *  тот же .part и дописывать в него параллельно. */
    private static final java.util.concurrent.atomic.AtomicBoolean RUNNING =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** Проверка/скачивание в фоне, ответ приходит в main thread. */
    public static void check(final Context ctx, final boolean manual, final Cb cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            Result r;
            if (!RUNNING.compareAndSet(false, true)) {
                r = new Result();
                r.status = "обновления уже проверяются";
            } else {
                try {
                    r = doCheck(app, manual);
                } catch (Throwable t) {
                    AppLog.e(TAG, "проверка обновления", t);
                    if (!manual) markChecked(app, System.currentTimeMillis());
                    r = new Result();
                    r.status = "обновления: ошибка — " + shortErr(t);
                } finally {
                    RUNNING.set(false);
                }
            }
            final Result out = r;
            main.post(() -> cb.onResult(out));
        }, "update-check").start();
    }

    /**
     * Убирает скачанный apk, если он уже не новее установленной версии:
     * после успешного обновления кэш на 80 МБ больше не нужен.
     * Не трогаем файл, если юзер отложил установку более новой версии.
     */
    public static void dropStaleCache(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String cached = sp.getString(KEY_CACHED, "");
            if (cached.isEmpty()) return;
            if (newer(cached, BuildConfig.VERSION_NAME)) return;
            clearApk(ctx);
            sp.edit().remove(KEY_CACHED).apply();
            AppLog.i(TAG, "кэш обновления " + cached + " больше не нужен — удалил");
        } catch (Throwable t) {
            AppLog.w(TAG, "очистка кэша: " + t);
        }
    }

    public static void clearApk(Context ctx) {
        try {
            File f = apkFile(ctx);
            if (f.exists()) f.delete();
        } catch (Throwable ignored) {
        }
    }

    /** Запускает системный установщик; false — нет файла или нет разрешения. */
    public static boolean install(Context ctx) {
        File f = apkFile(ctx);
        if (!f.exists() || f.length() < MIN_APK) return false;
        if (Build.VERSION.SDK_INT >= 26
                && !ctx.getPackageManager().canRequestPackageInstalls()) {
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Throwable t) {
                AppLog.w(TAG, "настройки установки: " + t);
            }
            return false;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(apkUri(ctx), "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        // на некоторых прошивках (Realme и т.п.) apk-интент открывает chooser
        // «чем открыть», где первым висит случайное приложение. Явно целимся
        // в системный установщик, если он сам объявил этот mime.
        Intent explicit = pickInstaller(ctx, i);
        try {
            ctx.startActivity(explicit != null ? explicit : i);
            return true;
        } catch (Throwable t) {
            AppLog.e(TAG, "установка", t);
            return false;
        }
    }

    private static Intent pickInstaller(Context ctx, Intent base) {
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            java.util.List<android.content.pm.ResolveInfo> list =
                    pm.queryIntentActivities(base, 0);
            for (android.content.pm.ResolveInfo ri : list) {
                android.content.pm.ActivityInfo ai = ri.activityInfo;
                if (ai == null || ai.packageName == null) continue;
                String pkg = ai.packageName.toLowerCase(java.util.Locale.ROOT);
                boolean sys = ai.applicationInfo != null
                        && (ai.applicationInfo.flags
                        & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
                // только системный установщик: сторонний apk с похожим именем
                // пакета не должен перехватывать кнопку «установить»
                if (sys && (pkg.contains("packageinstaller") || pkg.contains("package_installer"))) {
                    Intent out = new Intent(base);
                    out.setComponent(new android.content.ComponentName(ai.packageName, ai.name));
                    return out;
                }
            }
        } catch (Throwable t) {
            AppLog.w(TAG, "выбор установщика: " + t);
        }
        return null;
    }

    private static Result doCheck(Context ctx, boolean manual) throws Exception {
        Result r = new Result();
        long now = System.currentTimeMillis();
        long last = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_LAST, 0);
        if (!manual && now - last < AUTO_EVERY_MS) {
            r.status = "обновления: проверено недавно";
            return r;
        }

        AppLog.i(TAG, "смотрю последний релиз");
        JSONObject rel = httpJson(API);
        String tag = rel.optString("tag_name", "");
        if (tag.isEmpty()) tag = rel.optString("name", "?");
        String url = null;
        long size = 0;
        JSONArray assets = rel.optJSONArray("assets");
        if (assets != null)
        {
            String fallbackUrl = null;
            long fallbackSize = 0;
            for (int i = 0; i < assets.length(); i++)
            {
                JSONObject a = assets.optJSONObject(i);
                if (a == null) continue;
                String name = a.optString("name", "");
                if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) continue;
                String u = a.optString("browser_download_url", "");
                long sz = a.optLong("size", 0);
                if (u.isEmpty()) continue;
                // в релизе бывает два одинаковых apk; берём стабильное имя,
                // иначе первый попавшийся
                if (fallbackUrl == null) { fallbackUrl = u; fallbackSize = sz; }
                if (name.equalsIgnoreCase("vpn-cborchik.apk")) { url = u; size = sz; break; }
            }
            if (url == null) { url = fallbackUrl; size = fallbackSize; }
        }
        if (url == null || url.isEmpty()) {
            r.status = "обновления: в " + tag + " нет apk";
            markChecked(ctx, now);
            return r;
        }
        if (!newer(tag, BuildConfig.VERSION_NAME)) {
            r.status = "обновления: последняя версия " + tag;
            markChecked(ctx, now);
            return r;
        }

        r.version = tag;
        r.update = true;
        File dst = apkFile(ctx);
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        // уже скачан этот же релиз (например, юзер не дал установку с первого
        // раза) — не тянем 80 МБ заново
        if (dst.exists() && dst.length() >= MIN_APK && tag.equals(sp.getString(KEY_CACHED, ""))) {
            // кэш в приватной папке, но всё равно перепроверяем пакет и подпись:
            // ready=true не должен выдаваться по одному факту наличия файла
            if (verifyApk(ctx, dst) == VERIFY_OK) {
                r.ready = true;
                r.status = "обновления: " + tag + " скачано";
                markChecked(ctx, now);
                return r;
            }
            dst.delete();
            sp.edit().remove(KEY_CACHED).apply();
        }
        // авто-проверка не качает apk по мобильной сети: только сообщаем
        if (!manual && isMetered(ctx)) {
            r.status = "обновления: доступно " + tag + " (скачаю по wi-fi)";
            markChecked(ctx, now);
            return r;
        }
        if (size > MAX_APK) {
            r.status = "обновления: " + tag + " — apk слишком большой";
            markChecked(ctx, now);
            return r;
        }
        r.status = "обновления: качаю " + tag
                + (size > 0 ? " (" + (size / 1024 / 1024) + " МБ)" : "");
        AppLog.i(TAG, "качаю " + tag + " " + url);
        download(url, dst);
        long len = dst.length();
        if (len < MIN_APK) {
            dst.delete();
            throw new IOException("файл не похож на apk: " + len + " байт");
        }
        int verdict = verifyApk(ctx, dst);
        if (verdict != VERIFY_OK) {
            dst.delete();
            sp.edit().remove(KEY_CACHED).apply();
            r.update = true;
            r.version = tag;
            r.downloadUrl = url;
            r.mismatch = (verdict == VERIFY_SIGNATURE);
            if (verdict == VERIFY_SIGNATURE) {
                r.status = "обновления: " + tag + " — нужна переустановка (подпись изменилась)";
            } else if (verdict == VERIFY_PACKAGE) {
                r.status = "обновления: " + tag + " — apk другого пакета";
            } else {
                r.status = "обновления: " + tag + " — не удалось проверить apk";
            }
            AppLog.w(TAG, "apk отклонён: " + r.status);
            markChecked(ctx, now);
            return r;
        }
        sp.edit().putString(KEY_CACHED, tag).apply();
        r.ready = true;
        r.status = "обновления: " + tag + " скачано";
        markChecked(ctx, now);
        AppLog.i(TAG, "готово: " + dst + " (" + len + " байт)");
        return r;
    }

    private static void markChecked(Context ctx, long now) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_LAST, now).apply();
    }

    /**
     * apk должен быть нашим пакетом и подписан ключом, который система
     * примет поверх установленного. На API 28+ учитываем v3 lineage:
     * текущие подписи приложения должны быть в истории подписей нового apk
     * (смена ключа разрешена только если старый ключ есть в lineage).
     * На старых API сравниваем v1/v2-подписи напрямую.
     * Возвращает VERIFY_*: важно отличить «другой пакет» от «другая подпись»,
     * иначе после смены ключа юзер видит бесполезное «отказ» вместо
     * инструкции переустановить приложение.
     */
    private static int verifyApk(Context ctx, File apk) {
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            android.content.pm.PackageInfo mine;
            android.content.pm.PackageInfo info;
            String[] want;
            String[] got;
            if (Build.VERSION.SDK_INT >= 28) {
                mine = pm.getPackageInfo(ctx.getPackageName(),
                        android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                info = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                        android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                if (info == null || mine == null
                        || mine.signingInfo == null || info.signingInfo == null) {
                    return VERIFY_UNKNOWN;
                }
                want = digests(mine.signingInfo.getApkContentsSigners());
                got = digests(info.signingInfo.getApkContentsSigners());
                // v3 lineage: установщик разрешит апдейт, если ключи текущего
                // приложения есть в истории подписей нового apk. Проверять
                // надо «установленное ⊆ история нового», а не наоборот:
                // история нового содержит и старый, и новый ключ, поэтому
                // обратное включение всегда ложно и блокирует любой апдейт
                // с ротацией (1.7→1.8 и все последующие).
                try {
                    String[] hist = digests(info.signingInfo.getSigningCertificateHistory());
                    if (hist != null && hist.length > 0) got = hist;
                } catch (Throwable ignored) {
                }
            } else {
                mine = pm.getPackageInfo(ctx.getPackageName(),
                        android.content.pm.PackageManager.GET_SIGNATURES);
                info = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                        android.content.pm.PackageManager.GET_SIGNATURES);
                if (info == null || mine == null
                        || mine.signatures == null || info.signatures == null) {
                    return VERIFY_UNKNOWN;
                }
                want = digests(mine.signatures);
                got = digests(info.signatures);
            }
            if (!ctx.getPackageName().equals(info.packageName)) return VERIFY_PACKAGE;
            if (want == null || got == null || want.length == 0 || got.length == 0) {
                return VERIFY_UNKNOWN;
            }
            // got — ключи/история нового apk, want — чем подписан установленный.
            // каждый ключ установленного должен быть в множестве допустимых
            // ключей нового apk, иначе система не поставит его поверх.
            java.util.HashSet<String> set = new java.util.HashSet<>();
            for (String s : got) if (s != null) set.add(s);
            if (set.isEmpty()) return VERIFY_UNKNOWN;
            for (String s : want) {
                if (s == null || !set.contains(s)) return VERIFY_SIGNATURE;
            }
            return VERIFY_OK;
        } catch (Throwable t) {
            AppLog.w(TAG, "проверка apk: " + t);
            return VERIFY_UNKNOWN;
        }
    }

    private static String[] digests(android.content.pm.Signature[] sigs) {
        if (sigs == null) return null;
        String[] out = new String[sigs.length];
        for (int i = 0; i < sigs.length; i++) {
            if (sigs[i] == null) continue;
            try {
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                byte[] h = md.digest(sigs[i].toByteArray());
                StringBuilder sb = new StringBuilder(h.length * 2);
                for (byte b : h) sb.append(String.format("%02x", b));
                out[i] = sb.toString();
            } catch (Throwable t) {
                out[i] = null;
            }
        }
        return out;
    }

    private static boolean isMetered(Context ctx) {
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            return cm != null && cm.isActiveNetworkMetered();
        } catch (Throwable t) {
            return false;
        }
    }

    private static JSONObject httpJson(String url) throws Exception {
        HttpURLConnection c = open(url);
        try {
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException("github " + code);
            }
            long len = c.getContentLengthLong();
            if (len > MAX_JSON) throw new IOException("ответ github слишком большой: " + len);
            InputStream in = c.getInputStream();
            try {
                return new JSONObject(readAll(in, MAX_JSON));
            } finally {
                try { in.close(); } catch (Throwable ignored) { }
            }
        } finally {
            c.disconnect();
        }
    }

    private static void download(String url, File dst) throws Exception {
        Exception last = null;
        // .part привязан к URL (в нём тег версии): обрывок чужого релиза
        // не должен подмешиваться к новому apk
        File tmp = partFile(dst, url);
        for (int attempt = 1; attempt <= 4; attempt++) {
            try {
                downloadOnce(url, dst, tmp);
                cleanupParts(dst, tmp);
                return;
            } catch (Exception e) {
                last = e;
                long have = tmp.exists() ? tmp.length() : 0;
                AppLog.w(TAG, "скачивание apk, попытка " + attempt + "/4 (есть " + have + " б): " + e);
                if (attempt < 4) {
                    try {
                        Thread.sleep(1500L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        throw last != null ? last : new IOException("скачивание apk не удалось");
    }

    private static File partFile(File dst, String url) {
        return new File(dst.getParentFile(), dst.getName() + "." + Integer.toHexString(url.hashCode()) + ".part");
    }

    private static void cleanupParts(File dst, File keep) {
        try {
            File[] list = dst.getParentFile() == null ? null : dst.getParentFile().listFiles();
            if (list == null) return;
            String prefix = dst.getName() + ".";
            for (File f : list) {
                if (f.equals(keep)) continue;
                String n = f.getName();
                if (n.startsWith(prefix) && n.endsWith(".part")) f.delete();
            }
        } catch (Throwable ignored) { }
    }

    private static void downloadOnce(String url, File dst, File tmp) throws Exception {
        long have = tmp.exists() ? tmp.length() : 0;
        if (have > MAX_APK) {
            tmp.delete();
            have = 0;
        }
        HttpURLConnection c = open(url, have > 0 ? ("bytes=" + have + "-") : null);
        try {
            int code = c.getResponseCode();
            boolean append;
            if (code == 206 && have > 0) {
                append = true;
            } else if (code == 200) {
                // сервер не поддержал Range — качаем с нуля
                append = false;
                have = 0;
            } else {
                if (have > 0) tmp.delete(); // 416 и прочее: следующий заход с нуля
                throw new IOException("скачивание " + code);
            }
            long len = c.getContentLengthLong();
            long want = len > 0 ? have + len : -1;
            if (want > MAX_APK) throw new IOException("apk слишком большой: " + want);
            long got = have;
            try (InputStream in = c.getInputStream();
                 FileOutputStream out = new FileOutputStream(tmp, append)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    got += n;
                    if (got > MAX_APK) throw new IOException("apk больше допустимого размера");
                    if (want > 0 && got > want) throw new IOException("размер apk больше заявленного");
                    out.write(buf, 0, n);
                }
            }
            if (want > 0 && got != want) {
                throw new IOException("apk скачан не полностью: " + got + " из " + want);
            }
            if (got < MIN_APK) {
                throw new IOException("файл не похож на apk: " + got + " байт");
            }
            if (dst.exists() && !dst.delete()) throw new IOException("не удалил старый apk");
            if (!tmp.renameTo(dst)) throw new IOException("не переименовал apk");
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        return open(url, null);
    }

    private static HttpURLConnection open(String url, String range) throws Exception {
        // редиректы разворачиваем вручную: только https и только хосты GitHub,
        // иначе подменённый ответ/ссылка могут увести загрузку apk на чужой сервер
        String cur = url;
        for (int hop = 0; hop <= 5; hop++) {
            URL u = new URL(cur);
            if (!"https".equalsIgnoreCase(u.getProtocol())) {
                throw new IOException("только https: " + cur);
            }
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
            boolean allowed = host.equals("api.github.com")
                    || host.equals("github.com")
                    || host.endsWith(".github.com")
                    || host.endsWith(".githubusercontent.com");
            if (!allowed) throw new IOException("недопустимый хост: " + host);
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "vpn-cborchik");
            c.setRequestProperty("Accept", "application/vnd.github+json");
            if (range != null) c.setRequestProperty("Range", range);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("редирект без Location");
                cur = new URL(u, loc).toString();
                continue;
            }
            return c;
        }
        throw new IOException("слишком много редиректов");
    }

    /** JSON-ответы GitHub (листинг релиза) небольшие: защита от OOM при подмене */
    private static final long MAX_JSON = 4L * 1024L * 1024L;

    private static String readAll(InputStream in, long maxBytes) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        long total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > maxBytes) throw new IOException("ответ больше допустимого размера");
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    /** true, если remote-версия новее local. Тег может быть вида v1.2.3. */
    static boolean newer(String remote, String local) {
        int[] r = nums(remote);
        int[] l = nums(local);
        int len = Math.max(r.length, l.length);
        for (int i = 0; i < len; i++) {
            int a = i < r.length ? r[i] : 0;
            int b = i < l.length ? l[i] : 0;
            if (a != b) return a > b;
        }
        return false;
    }

    private static int[] nums(String v) {
        if (v == null) return new int[0];
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash > 0) s = s.substring(0, dash);
        String[] parts = s.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", ""));
            } catch (Throwable t) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static String shortErr(Throwable t) {
        String m = t.getMessage();
        return (m == null || m.isEmpty()) ? t.getClass().getSimpleName() : m;
    }
}
