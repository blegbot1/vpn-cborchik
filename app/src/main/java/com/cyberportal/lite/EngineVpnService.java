package com.cyberportal.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.VpnService;
import android.os.Build;
import android.os.PowerManager;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import gfvpnclient.ClientConfig;
import gfvpnclient.ClientResult;
import gfvpnclient.Gfvpnclient;
import gfvpnclient.NodeInfoCallback;
import gfvpnclient.StatusCallback;
import go.Seq;
import io.github.romanvht.byedpi.core.TProxyService;

/**
 * Подключение к серверам через встроенный движок libgojni.so.
 * VpnService TUN -> hev-socks5-tunnel -> 127.0.0.1:<port из Gfvpnclient.start()>.
 *
 * Нативные объекты (движок, hev) общие на процесс, поэтому каждая сессия
 * помечается номером (gen): старый worker не имеет права освободить ресурсы
 * нового туннеля. Остановка движка вынесена в отдельный поток — нативный stop
 * может ждать сетевой start и вешать main thread (ANR).
 */
public class EngineVpnService extends VpnService {

    public static final String ACTION_START = "com.cyberportal.lite.ENGINE_START";
    public static final String ACTION_STOP = "com.cyberportal.lite.ENGINE_STOP";
    /** аварийное снятие процесса: нативный start на мёртвом сервере может
     *  висеть минутами и держать nativeLock, блокируя следующий запуск. */
    public static final String ACTION_ABORT = "com.cyberportal.lite.ENGINE_ABORT";
    public static final String EXTRA_SELECTION = "selection";
    public static final String EXTRA_TRANSPORT = "transport";

    private static final String TAG = "CPLite/Engine";
    private static final String CHANNEL = "cplite_vpn";
    private static final int NOTIF_ID = 1003;

    /** настройки сервиса в отдельном файле: процесс :engine не должен трогать pref UI. */
    private static final String PREFS = "engine";
    private static final String KEY_SELECTION = "engine_last_selection";
    private static final String KEY_TRANSPORT = "engine_last_transport";

    private static final String TUN_ADDR = "198.18.0.1";
    private static final int TUN_PREFIX = 32;
    private static final String TUN_ADDR6 = "fc00::1";
    private static final int TUN_PREFIX6 = 128;
    private static final int MTU = 8500;

    private static volatile boolean running;
    private static volatile String lastStatus = "";
    private static volatile int socksPort = -1;
    /** WakeLock: держит CPU пробуждённым, пока туннель поднят, иначе Doze убьёт соединение.
     *  поле экземпляра: onDestroy старого сервиса не должен снимать лок нового. */
    private PowerManager.WakeLock wakeLock;

    private ParcelFileDescriptor tun;
    /** какой сессии принадлежит tun: старый worker не должен закрыть новый туннель */
    private volatile int tunGen;
    private Thread worker;
    private volatile boolean statsStop;
    private final Object startLock = new Object();
    /** lock общий на процесс: движок один, а экземпляров сервиса может быть два при рестарте */
    private static final Object nativeLock = new Object();
    private volatile boolean starting;
    /** нативные ресурсы тоже глобальные: помним, какая сессия их создала */
    private static volatile boolean engineStarted;
    private static volatile boolean hevStarted;
    private static volatile int engineGen;
    private static volatile int hevGen;
    private volatile boolean stopRequested;
    private volatile boolean destroyed;
    /** номер сессии: старый worker/статистика не имеют права трогать новый туннель */
    private static volatile int runGen;
    /** последний startId, выданный системе: stopSelf(startId) не убьёт более новый старт */
    private volatile int lastStartId;

    /** остановка в фоне: нативный stop может ждать сетевой start и вешать main thread */
    private static final ExecutorService stopExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "engine-stop");
        t.setDaemon(true);
        return t;
    });

    public static boolean isRunning() {
        return running;
    }

    /** принудительно сбросить флаг (используется при stopService из UI) */
    public static void markStopped() {
        running = false;
    }

    public static String lastStatus() {
        return lastStatus;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,
                    "VPN", NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        lastStartId = startId;
        if (ACTION_ABORT.equals(action)) {
            // запуск через startForegroundService обязан сразу перейти в foreground
            startForeground(NOTIF_ID, notification("отключение..."));
            AppLog.w(TAG, "abort: kill engine process");
            // забываем выбор: после killProcess система не должна поднять
            // сервис обратно на том же (возможно зависшем) сервере
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .remove(KEY_SELECTION).remove(KEY_TRANSPORT).apply();
            markStopFlags();
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            stopSelf();
            // единственный способ прервать Gfvpnclient.start, зажавший nativeLock
            android.os.Process.killProcess(android.os.Process.myPid());
            return START_NOT_STICKY;
        }
        if (ACTION_STOP.equals(action) || (intent == null && lastSelection().isEmpty())) {
            startForeground(NOTIF_ID, notification("отключение..."));
            // явный стоп или система подняла сервис, а конфига для восстановления
            // нет — гасим; сохранённый выбор чистим, чтобы не поднимать VPN сам
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .remove(KEY_SELECTION).remove(KEY_TRANSPORT).apply();
            final int g = runGen;
            // инвалидируем текущую сессию: worker, который сейчас ждёт join
            // старого потока, иначе после join сбросит stop-флаг и подключится
            // вопреки нажатому «стоп» (UI уже показывает «отключено»)
            runGen++;
            boolean was = running;
            markStopFlags();
            // tun закрываем сразу: releaseNatives может застрять на nativeLock,
            // если Gfvpnclient.start() всё ещё висит на мёртвом сервере
            closeTun(tun);
            stopExec.execute(() -> releaseNatives(g));
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            if (was) broadcast("статус: отключено");
            // stopSelf(startId), а не stopSelf(): если сразу после стопа пришёл
            // новый старт, его startId новее и сервис не должен умереть
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        // повторный старт: гасим старую сессию, но только в фоновом worker —
        // нативный stop может ждать сетевой start и вешать main thread
        final int prevGen = runGen;
        final int gen;
        synchronized (startLock) {
            if (running || starting || (worker != null && worker.isAlive())) {
                stopRequested = true;
                statsStop = true;
            }
            gen = ++runGen;
            starting = true;
        }

        // intent == null — процесс сервиса пересоздан системой: берём прошлый
        // выбор из prefs, иначе VPN замолкал бы навсегда (раньше здесь был стоп)
        String sel;
        String tr;
        if (intent == null) {
            SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
            sel = sp.getString(KEY_SELECTION, "");
            tr = sp.getString(KEY_TRANSPORT, "");
            AppLog.i(TAG, "сервис пересоздан — восстанавливаю " + sel);
        } else {
            sel = intent.getStringExtra(EXTRA_SELECTION);
            tr = intent.getStringExtra(EXTRA_TRANSPORT);
        }
        if (sel == null) sel = "";
        if (tr == null) tr = "";
        if (sel.trim().isEmpty()) {
            starting = false;
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_SELECTION, sel).putString(KEY_TRANSPORT, tr).apply();
        AppLog.i(TAG, "start selection=" + sel);

        startForeground(NOTIF_ID, notification("подключение..."));

        final String selection = sel;
        final String transport = tr;
        final Thread prev = worker;

        worker = new Thread(() -> {
            if (prev != null && prev != Thread.currentThread()) {
                try {
                    prev.join(8000L);
                } catch (InterruptedException ignored) {
                }
            }
            // прошлый worker мог ещё не отпустить stopExec — ждём нативные
            // остановки, затем освобождаем ресурсы прошлой сессии
            awaitNativeStops(8000L);
            // освобождаем ресурсы прошлой сессии, не трогая новую
            stopAll(prevGen, true);
            if (destroyed) return;
            stopRequested = false;
            statsStop = false;
            runEngine(gen, selection, transport);
        }, "engine-tunnel");
        worker.start();
        return START_STICKY;
    }

    private String lastSelection() {
        String s = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_SELECTION, "");
        return s == null ? "" : s;
    }

    private boolean cancelled(int gen) {
        return stopRequested || gen != runGen;
    }

    /** Остановить сервис только если сессия gen всё ещё текущая, и по последнему
     *  startId: иначе старый worker, застрявший в stopAll(), после ошибки убивал
     *  stopSelf() уже новый старт (gen=2) и UI висел в «Подключение…» до таймаута. */
    private void stopSelfIfCurrent(int gen) {
        synchronized (startLock) {
            if (gen != runGen) return;
            stopSelf(lastStartId);
        }
    }

    private void runEngine(int gen, String selection, String transport) {
        try {
            if (cancelled(gen) || destroyed) return;
            Builder b = new Builder();
            b.setSession("vpn-cborchik");
            b.setBlocking(false);
            b.setMtu(MTU);
            b.addAddress(TUN_ADDR, TUN_PREFIX);
            b.addDnsServer("198.18.0.2");
            b.addDnsServer("1.1.1.1");
            b.addAddress(TUN_ADDR6, TUN_PREFIX6);
            b.addDnsServer("2606:4700:4700::1111");
            b.addRoute("0.0.0.0", 0);
            b.addRoute("::", 0);
            try {
                b.addDisallowedApplication(getPackageName());
            } catch (Exception ignored) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                b.setMetered(false);
            }
            ParcelFileDescriptor myTun = b.establish();
            if (myTun == null) throw new IllegalStateException("establish() вернул null");
            tun = myTun;
            tunGen = gen;
            if (cancelled(gen)) {
                closeTun(myTun);
                return;
            }

            Seq.setContext(getApplicationContext());
            Gfvpnclient.setStatusCallback(new StatusCallback() {
                @Override
                public void onStatusUpdate(String status, String detail) {
                    String msg = status == null ? "" : status;
                    if (detail != null && !detail.isEmpty()) msg = msg + " | " + detail;
                    lastStatus = msg;
                    AppLog.i(TAG, "status: " + msg);
                    broadcast("статус: " + msg);
                }
            });
            Gfvpnclient.setNodeInfoCallback(new NodeInfoCallback() {
                @Override
                public void onNodeInfoUpdate(long id, String a, String b2, String c, String d, String e) {
                    AppLog.i(TAG, "node " + id + ": " + a + " " + b2 + " " + c + " " + d + " " + e);
                    String label = (c == null || c.isEmpty()) ? a : c;
                    if (label != null && !label.isEmpty()) broadcast("сервер: " + label);
                }
            });

            ClientConfig cfg = new ClientConfig();
            cfg.setWorkDir(getFilesDir().getAbsolutePath());
            cfg.setSimultaneousConnections(0);
            cfg.setLocaleCountryCode("RU");
            cfg.setForceConfigCountry("");
            cfg.setClientIdentifier(clientId());
            cfg.setServerSelection(selection == null || selection.isEmpty() ? "auto" : selection);
            cfg.setTransport(transport == null ? "" : transport);
            cfg.setNodeRotationEnabled("");
            cfg.setMaxConcurrentAttempts(0);
            cfg.setUseRemoteConfig("true");
            cfg.setUseCachedNodes("");
            cfg.setSplitTunnelEnabled("false");
            cfg.setSocksAuthEnabled("false");

            broadcast("движок: запуск...");
            if (cancelled(gen)) {
                closeTun(myTun);
                return;
            }
            ClientResult res;
            synchronized (nativeLock) {
                if (cancelled(gen)) throw new IllegalStateException("остановлено");
                engineGen = gen;
                res = Gfvpnclient.start(cfg);
                // флаг только после успешного start: если start бросит, stop()
                // по неинициализированному движку не должен вызываться
                engineStarted = true;
            }
            if (cancelled(gen)) {
                releaseNatives(gen);
                return;
            }
            Exception err = res == null ? new IllegalStateException("start() вернул null") : res.getError();
            if (err != null) {
                broadcast("движок: ошибка " + err.getMessage());
                AppLog.e(TAG, "engine error", err);
                stopAll(gen, false);
                try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
                stopSelfIfCurrent(gen);
                return;
            }

            int port = (int) res.getPort();
            AppLog.i(TAG, "engine port " + port);
            if (port <= 0) throw new IllegalStateException("движок не дал socks-порт");

            File hev = new File(getCacheDir(), "cplite-engine.yaml");
            write(hev, hevConfig(port));
            try {
                synchronized (nativeLock) {
                    if (statsStop || cancelled(gen)) throw new IllegalStateException("остановлено");
                    // флаг ставим только после успешного старта: иначе stop дёрнется
                    // на неинициализированном туннеле и движок упадёт
                    TProxyService.TProxyStartService(hev.getAbsolutePath(), myTun.getFd());
                    hevStarted = true;
                    hevGen = gen;
                }
            } catch (Throwable t) {
                throw new IllegalStateException("hev не стартовал: " + t);
            }
            if (cancelled(gen)) {
                releaseNatives(gen);
                return;
            }

            // публикация под тем же startLock, что и markStopFlags: иначе стоп
            // между running=true и acquireWakeLock оставлял вечный WakeLock,
            // повторное уведомление «подключено» и ложный broadcast после стопа
            boolean published = false;
            synchronized (startLock) {
                if (!cancelled(gen) && !destroyed) {
                    socksPort = port;
                    running = true;
                    acquireWakeLock();
                    updateNotification("подключено");
                    broadcast("статус: подключено (vpn-cborchik, порт " + port + ")");
                    AppLog.i(TAG, "connected via socks " + port);
                    startStats(port, gen);
                    Usage.sessionStart(this, "");
                    Usage.noteState(this, true);
                    published = true;
                }
            }
            if (!published) {
                releaseNatives(gen);
                return;
            }
        } catch (Throwable t) {
            if (cancelled(gen)) {
                // это старая сессия: новый старт уже ждёт её смерти
                releaseNatives(gen);
                return;
            }
            AppLog.e(TAG, "start failed", t);
            broadcast("ошибка: " + t);
            stopAll(gen, false);
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            stopSelfIfCurrent(gen);
        } finally {
            synchronized (startLock) {
                if (gen == runGen) starting = false;
            }
        }
    }

    /** освободить нативные ресурсы конкретной сессии; чужие не трогаем */
    private void releaseNatives(int gen) {
        if (gen <= 0) return;
        try {
            synchronized (nativeLock) {
                if (hevStarted && hevGen == gen) {
                    hevStarted = false;
                    hevGen = 0;
                    TProxyService.TProxyStopService();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            synchronized (nativeLock) {
                if (engineStarted && engineGen == gen) {
                    engineStarted = false;
                    engineGen = 0;
                    Gfvpnclient.stop();
                }
            }
        } catch (Throwable ignored) {
        }
        if (tunGen == gen) closeTun(tun);
    }

    private void closeTun(ParcelFileDescriptor fd) {
        try {
            if (fd != null) fd.close();
        } catch (Throwable ignored) {
        }
        if (tun == fd) {
            tun = null;
            tunGen = 0;
        }
    }

    /**
     * Живая статистика движка: TProxyGetStats даёт [tx_packets, tx_bytes,
     * rx_packets, rx_bytes]; пинг меряем через TCP до 1.1.1.1 (приложение
     * исключено из VPN, поэтому это реальный путь).
     */
    private void startStats(final int port, final int gen) {
        Thread t = new Thread(() -> {
            long prevRx = -1;
            long prevTx = -1;
            long prevAt = 0;
            long ping = -1;
            int tick = 0;
            while (!statsStop && running && gen == runGen) {
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                if (statsStop || !running || gen != runGen) return;
                long rx = -1;
                long tx = -1;
                try {
                    long[] s;
                    synchronized (nativeLock) {
                        if (statsStop || !running || gen != runGen) return;
                        s = TProxyService.TProxyGetStats();
                    }
                    if (s != null && s.length >= 4) {
                        tx = s[1];
                        rx = s[3];
                    }
                } catch (Throwable e) {
                    AppLog.w(TAG, "stats failed: " + e);
                }
                long now = System.currentTimeMillis();
                long rxSpeed = -1;
                long txSpeed = -1;
                if (rx >= 0 && prevRx >= 0 && now > prevAt) {
                    double dt = (now - prevAt) / 1000.0;
                    long drx = rx - prevRx;
                    long dtx = tx - prevTx;
                    if (drx >= 0) rxSpeed = (long) (drx / dt);
                    if (dtx >= 0) txSpeed = (long) (dtx / dt);
                    Usage.add(this, drx, dtx, dt);
                    if (tick % 30 == 0) Usage.save(this, false);
                }
                if (rx >= 0) prevRx = rx;
                if (tx >= 0) prevTx = tx;
                prevAt = now;

                if (tick++ % 3 == 0) {
                    // пинг меряем напрямую: приложение исключено из VPN,
                    // зато не дёргаем SOCKS-порт движка лишними коннектами
                    ping = Stats.pingTcp("1.1.1.1", 443, 2500);
                }
                // пинг мог занять 2.5 с — за это время сервис могли остановить;
                // после стопа не шлём запоздалый stats, иначе UI снова «Подключено»
                if (statsStop || !running || gen != runGen) return;
                // уведомление раз в 4 с, broadcast для UI — каждые 2 с
                if (tick % 2 == 0) updateNotification(Stats.line(rxSpeed, txSpeed, ping));
                broadcastStats(rxSpeed, txSpeed, ping, rx, tx);
            }
        }, "engine-stats");
        t.setDaemon(true);
        t.start();
    }

    private void broadcastStats(long rx, long tx, long ping, long rxTotal, long txTotal) {
        Intent i = new Intent(MainActivity.ACTION_STATS);
        i.setPackage(getPackageName());
        i.putExtra(MainActivity.EXTRA_RX, rx);
        i.putExtra(MainActivity.EXTRA_TX, tx);
        i.putExtra(MainActivity.EXTRA_PING, ping);
        i.putExtra(MainActivity.EXTRA_RX_TOTAL, rxTotal);
        i.putExtra(MainActivity.EXTRA_TX_TOTAL, txTotal);
        i.putExtra(MainActivity.EXTRA_SRC, MainActivity.SRC_ENGINE);
        sendBroadcast(i);
    }

    private String hevConfig(int port) {
        StringBuilder s = new StringBuilder();
        s.append("misc:\n");
        s.append("  task-stack-size: 20480\n");
        s.append("  connect-timeout: 10000\n");
        s.append("  read-write-timeout: 300000\n");
        s.append("tunnel:\n");
        s.append("  mtu: ").append(MTU).append('\n');
        s.append("socks5:\n");
        s.append("  port: '").append(port).append("'\n");
        s.append("  address: '127.0.0.1'\n");
        s.append("  udp: 'tcp'\n");
        s.append("  pipeline: 'true'\n");
        s.append("mapdns:\n");
        s.append("  address: '198.18.0.2'\n");
        s.append("  port: 53\n");
        s.append("  network: '100.64.0.0'\n");
        s.append("  netmask: '255.192.0.0'\n");
        s.append("  cache-size: 10000\n");
        return s.toString();
    }

    /** удерживаем CPU пробуждённым, пока туннель жив — иначе Doze убьёт соединение. */
    private void acquireWakeLock() {
        if (wakeLock != null) return;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CPLite:EngineTunnel");
                wakeLock.setReferenceCounted(false);
                // без таймаута: таймер на 10 минут истлевал, поле оставалось
                // ненулевым и WakeLock больше не брался — Doze убивал туннель
                wakeLock.acquire();
                AppLog.i(TAG, "wakelock acquired");
            }
        } catch (Throwable t) {
            AppLog.w(TAG, "wakelock acquire failed: " + t);
        }
    }

    private void releaseWakeLock() {
        if (wakeLock == null) return;
        try {
            wakeLock.release();
        } catch (Throwable ignored) { }
        wakeLock = null;
    }

    /** Дождаться завершения фоновых releaseNatives перед новым стартом. */
    private static void awaitNativeStops(long maxMs) {
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        try {
            stopExec.execute(latch::countDown);
            latch.await(maxMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable ignored) {
        }
    }

    private void markStopFlags() {
        synchronized (startLock) {
            stopRequested = true;
            statsStop = true;
            running = false;
            starting = false;
            socksPort = -1;
            releaseWakeLock();
        }
        Usage.noteState(this, false);
        Usage.save(this, true);
    }

    private void stopAll(int gen, boolean silent) {
        boolean was = running;
        markStopFlags();
        releaseNatives(gen);
        if (was && !silent) broadcast("статус: отключено");
    }

    @Override
    public void onRevoke() {
        AppLog.w(TAG, "VPN отозван (другой VPN или системные настройки)");
        final int g = runGen;
        runGen++; // отозванный туннель не должен «дооживать» из worker'а
        markStopFlags();
        closeTun(tun);
        stopExec.execute(() -> releaseNatives(g));
        stopSelf();
    }

    @Override
    public void onDestroy() {
        AppLog.i(TAG, "сервис уничтожен");
        destroyed = true;
        final int g = runGen;
        markStopFlags();
        closeTun(tun);
        stopExec.execute(() -> releaseNatives(g));
        super.onDestroy();
    }

    private String clientId() {
        // отдельный файл настроек: сервис живёт в процессе :engine и не должен
        // перезаписывать общий cyberportal_lite из другого процесса
        SharedPreferences sp = getSharedPreferences("engine", MODE_PRIVATE);
        String id = sp.getString("engine_client_id", "");
        if (id == null || id.isEmpty()) {
            id = UUID.randomUUID().toString().replace("-", "");
            sp.edit().putString("engine_client_id", id).apply();
        }
        return id;
    }

    private void broadcast(String msg) {
        lastStatus = msg;
        Intent i = new Intent(MainActivity.ACTION_STATE);
        i.setPackage(getPackageName());
        i.putExtra(MainActivity.EXTRA_MSG, msg);
        i.putExtra(MainActivity.EXTRA_SRC, MainActivity.SRC_ENGINE);
        sendBroadcast(i);
    }

    private void updateNotification(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_ID, notification(text));
    }

    private Notification notification(String text) {
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        String line1 = text;
        String line2 = null;
        int nl = text == null ? -1 : text.indexOf('\n');
        if (nl >= 0) {
            line1 = text.substring(0, nl);
            line2 = text.substring(nl + 1);
        }
        // одна строка без BigTextStyle: раньше текст дублировался в развёрнутом виде
        b.setContentTitle("vpn-cborchik")
                .setContentText(line2 == null ? line1 : line1 + "   " + line2)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false);
        return b.build();
    }

    private static void write(File f, String s) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }
}
