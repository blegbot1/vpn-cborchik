package com.cyberportal.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.VpnService;
import android.os.Build;
import android.os.PowerManager;
import android.os.ParcelFileDescriptor;

import org.amnezia.awg.GoBackend;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ручной WARP / WireGuard / AmneziaWG через libam-go.so.
 * VpnService TUN -> awg-go (awgTurnOn) -> сервер.
 */
public class WarpTunnelService extends VpnService {

    public static final String ACTION_START = "com.cyberportal.lite.WARP_START";
    public static final String ACTION_STOP = "com.cyberportal.lite.WARP_STOP";
    /** аварийный сброс: убивает процесс, если нативный start завис и держит tun. */
    public static final String ACTION_ABORT = "com.cyberportal.lite.WARP_ABORT";
    public static final String EXTRA_RAW = "raw";

    private static final String TAG = "CPLite/Warp";
    private static final String CHANNEL = "cplite_vpn";
    private static final int NOTIF_ID = 1002;

    /** свой файл настроек: сервис живёт в :warp и не должен затирать общий pref UI. */
    private static final String PREFS = "warp";
    private static final String KEY_RAW = "warp_last_raw";
    private static final String KEY_WANT = "warp_want";
    /** handshake WireGuard обновляется каждые ~2 мин; дольше — туннель мёртв. */
    private static final long HANDSHAKE_STALE_MS = 210000L;
    /** не перезапускать туннель чаще, чем раз в 15 с (шторм смены сети). */
    private static final long NET_RESTART_GAP_MS = 15000L;

    private static volatile boolean running;
    private static volatile String lastStatus = "";
    /** порт, на котором в этом процессе последний раз был handshake. */
    private static volatile String lastGoodPort = "";
    /** endpoint-IP, на котором в этом процессе последний раз был handshake. */
    private static volatile String lastGoodHost = "";
    /** отпечаток конфига, к которому относятся lastGoodHost/lastGoodPort. */
    private static volatile int lastGoodSig = 0;
    /** WakeLock: держит CPU пробуждённым, пока туннель поднят, иначе Doze убьёт соединение.
     *  поле экземпляра: onDestroy старого сервиса не должен снимать лок нового. */
    private PowerManager.WakeLock wakeLock;
    /**
     * Anycast-IP Cloudflare WARP. Если домен/DNS режут или конкретный IP
     * заблокирован — перебираем напрямую, не полагаясь на резолв.
     */
    private static final String[] WARP_HOSTS = {
            "162.159.192.1", "162.159.192.2", "162.159.192.6",
            "162.159.193.1", "162.159.193.2", "162.159.195.1",
            "188.114.96.1", "188.114.97.1", "188.114.98.1", "188.114.99.1"
    };
    /** бюджет перебора endpoint'ов в одной попытке подключения, мс.
     *  Пока идёт перебор, tun уже поднят на 0.0.0.0/0 и трафик чёрной дырой
     *  уходит в мёртвый туннель — поэтому держим окно коротким, чтобы
     *  «неудачное подключение» не отбирало интернет надолго. */
    private static final long CONNECT_BUDGET_MS = 45000L;

    /** сериализует старт/стоп/перезапуск сессий: сеть, watchdog и UI не должны
     *  поднимать два worker'а одновременно. */
    private final Object stateLock = new Object();
    private Thread worker;
    private volatile int handle = -1;
    /** сериализует все нативные вызовы awg (turnOn/getConfig/turnOff) — иначе use-after-free. */
    /** lock общий на процесс: libam-go один, экземпляров сервиса при рестарте может быть два */
    private static final Object nativeLock = new Object();
    /** нативный turnOff — в фоне, чтобы не вешать main thread (onRevoke/onDestroy) */
    private static final ExecutorService stopExec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "awg-stop");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean monitorStop;
    /** номер запуска: старый worker обязан умереть, даже если monitorStop сброшен. */
    private static volatile long runGen;
    /** какой запуск принадлежит этому экземпляру сервиса (0 — нет активного) */
    private volatile long myGen;
    private volatile long lastPing = -1;
    /** локальный WARP-релей (подставляет reserved из client_id), если нужен. */
    private volatile WarpRelay relay;
    /** настоящий endpoint для UI, когда движок смотрит на локальный релей. */
    private volatile String displayEndpoint = "";
    /** слушатель смены сети: после Wi-Fi → LTE старый UDP-сокет часто мёртв. */
    private ConnectivityManager.NetworkCallback netCallback;
    private volatile long lastNetRestart = 0;
    /** сколько раз watchdog уже перезапускал мёртвый канал в этой сессии.
     *  один авто-рестарт, иначе при «handshake есть, данных нет» получаем
     *  бесконечный цикл переподключений и VPN так и не отпускает интернет. */
    private volatile int watchdogRestarts = 0;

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
        watchNetwork();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);

        if (ACTION_ABORT.equals(action)) {
            // запуск через startForegroundService обязан сразу перейти в foreground
            startForeground(NOTIF_ID, notification("отключение..."));
            AppLog.w(TAG, "abort: kill warp process");
            // забываем конфиг: после killProcess система не должна поднять
            // сервис обратно на том же (возможно зависшем) endpoint'е
            sp.edit().putBoolean(KEY_WANT, false).remove(KEY_RAW).apply();
            running = false;
            monitorStop = true;
            myGen = 0;
            handle = -1;
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            stopSelf();
            // единственный способ прервать нативный awgTurnOn, зажавший nativeLock
            android.os.Process.killProcess(android.os.Process.myPid());
            return START_NOT_STICKY;
        }

        if (ACTION_STOP.equals(action)) {
            startForeground(NOTIF_ID, notification("отключение..."));
            // явный стоп: забываем конфиг, иначе система поднимет сервис обратно
            AppLog.i(TAG, "явный стоп");
            sp.edit().putBoolean(KEY_WANT, false).remove(KEY_RAW).apply();
            stopTunnel();
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            // не stopSelf(): если сразу после стопа пришёл новый старт,
            // его startId новее и сервис должен остаться жить
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        String raw;
        if (intent == null) {
            // система пересоздала сервис после kill/заморозки: продолжаем то же
            // соединение. Раньше здесь стоял «стоп» — VPN молча выключался.
            if (!sp.getBoolean(KEY_WANT, false)) {
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            raw = sp.getString(KEY_RAW, null);
            AppLog.i(TAG, "сервис пересоздан — восстанавливаю туннель");
        } else {
            raw = intent.getStringExtra(EXTRA_RAW);
        }
        // пустой интент (система/am без extras) — тоже не теряем прошлый конфиг
        if (raw == null || raw.trim().isEmpty()) raw = sp.getString(KEY_RAW, null);

        // повторный старт поверх активного туннеля — сначала снять старый.
        // startForeground вызываем ДО любого нативного stop: иначе система
        // успевает убить сервис за невызов startForeground (ANR/краш).
        startForeground(NOTIF_ID, notification("подключение..."));
        String res = raw;
        if (res == null || res.trim().isEmpty()) {
            // нет конфига — берём встроенный WARP-пример
            res = loadDefault();
        }
        final String payload = res;
        synchronized (stateLock) {
            if (running) {
                // перезапуск самим сервисом не должен выглядеть для UI как
                // «неожиданный обрыв» (иначе Kill Switch поднимает ложную тревогу)
                stopTunnel(true);
            }
            monitorStop = false;
            watchdogRestarts = 0;
            final long gen = ++runGen;
            myGen = gen;

            if (payload == null || payload.trim().isEmpty()) {
                broadcast("статус: пустой конфиг");
                sp.edit().putBoolean(KEY_WANT, false).apply();
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf(startId);
                return START_NOT_STICKY;
            }

            // запоминаем живой конфиг: при пересоздании процесса поднимем его же
            sp.edit().putString(KEY_RAW, payload).putBoolean(KEY_WANT, true).apply();
            worker = new Thread(() -> runTunnel(payload, gen), "awg-tunnel");
            worker.start();
        }
        return START_STICKY;
    }

    /** «маскировка» из настроек UI; по умолчанию включена. */
    private boolean maskingEnabled() {
        return getSharedPreferences("cyberportal_lite", MODE_PRIVATE)
                .getBoolean("warp_mask", true);
    }

    private String loadDefault() {        try (java.io.InputStream in = getAssets().open("warp_test.conf")) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Wi-Fi ↔ LTE: старый UDP-сокет остаётся «живым», но пакеты уже не ходят. */
    private void watchNetwork() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm == null) return;
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    onNetChanged();
                }

                @Override
                public void onLost(Network network) {
                    onNetChanged();
                }
            };
            cm.registerDefaultNetworkCallback(netCallback);
        } catch (Throwable t) {
            AppLog.w(TAG, "network callback: " + t);
        }
    }

    private void onNetChanged() {
        if (!running) return;
        long now = System.currentTimeMillis();
        if (now - lastNetRestart < NET_RESTART_GAP_MS) return;
        lastNetRestart = now;
        final String raw = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_RAW, null);
        if (raw == null || raw.trim().isEmpty()) return;
        // запоминаем поколение: если за 2.5 с пользователь переключил конфиг или
        // нажал «стоп», отложенный реконнект не должен откатывать его назад
        final long gen = runGen;
        AppLog.i(TAG, "смена сети — переподключаюсь");
        new Thread(() -> {
            try { Thread.sleep(2500); } catch (InterruptedException ignored) { }
            restartTunnel(raw, gen);
        }, "awg-net").start();
    }

    /** Внутренний перезапуск на том же конфиге (без участия UI).
     *  expectGen — поколение, чей watchdog/сеть просит рестарт: если сессия уже
     *  сменилась (стоп, новый конфиг), чужой рестарт игнорируется. */
    private boolean restartTunnel(String raw, long expectGen) {
        synchronized (stateLock) {
            if (expectGen != runGen) return true; // сессия сменилась — не мешаем новой
            if (!running) return false;
            if (raw == null || raw.trim().isEmpty()) return false;
            stopTunnel(true);
            monitorStop = false;
            final long gen = ++runGen;
            myGen = gen;
            worker = new Thread(() -> runTunnel(raw, gen), "awg-tunnel");
            worker.start();
            return true;
        }
    }

    private void runTunnel(String raw, long gen) {
        try {
            WarpConfig cfg = WarpConfig.parse(raw);
            AppLog.i(TAG, "awg version " + GoBackend.awgVersion());

            String base = resolveEndpoint(cfg.raw);
            byte[] reserved = reservedBytes(cfg.raw);
            boolean useRelay = reserved != null && !isZeroReserved(reserved);
            // Cloudflare-признак считаем по ИСХОДНОМУ конфигу: после resolveEndpoint
            // engage.cloudflareclient.com уже заменён на IP, и подменённый DNS-ответ
            // (не 162.159/188.114) выключал DPI-маскировку и ротацию anycast.
            boolean cfCfg = isCloudflare(cfg.raw, endpointHost(cfg.raw))
                    || isCloudflare(base, endpointHost(base));
            // настройки DPI-маскировки из UI (обманки I, jitter, агрессив, ротация IP)
            WarpRegistrar.MaskOpts maskOpts = WarpRegistrar.MaskOpts.fromPrefs(
                    getSharedPreferences("cyberportal_lite", MODE_PRIVATE));
            java.util.List<String[]> attempts =
                    candidateEndpoints(base, raw.hashCode(), maskOpts.rotateHost);
            long deadline = System.currentTimeMillis() + CONNECT_BUDGET_MS;
            int good = -1;
            WarpRelay goodRelay = null;
            String goodHost = "";
            String goodPort = "";
            String lastErr = "нет ответа от сервера (handshake)";
            AppLog.i(TAG, "dpi masking " + (maskingEnabled() ? "on" : "off"));
            // прошлая сессия могла оставить awgTurnOff в stopExec: новый turnOn
            // не должен обгонять его и работать с тем же общим libam-go
            awaitNativeStops(8000L);

            for (String[] attempt : attempts) {
                String host = attempt[0];
                String port = attempt[1];
                if (gen != runGen || monitorStop) throw new IllegalStateException("остановлено");
                long left = deadline - System.currentTimeMillis();
                if (left < 900) {
                    AppLog.w(TAG, "connect budget exhausted after " + attempts.indexOf(attempt) + " attempts");
                    break;
                }

                WarpRelay r = null;
                try {
                String ini;
                if (useRelay) {
                    try {
                        r = WarpRelay.start(this, host, parseIntSafe(port, WarpRegistrar.DEFAULT_PORT), reserved);
                        // движок должен смотреть в локальный релей, а не на реальный host
                        ini = withEndpoint(base, "127.0.0.1", String.valueOf(r.port()));
                    } catch (Throwable e) {
                        AppLog.w(TAG, "relay start failed: " + e);
                        ini = withEndpoint(base, host, port);
                    }
                } else {
                    ini = withEndpoint(base, host, port);
                }
                ini = stripReserved(ini);
                ini = WarpRegistrar.hardenForDpi(ini, maskingEnabled(), cfCfg, maskOpts);
                broadcast("статус: подключение (" + host + ":" + port + ")...");

                Builder b = new Builder();
                b.setSession("vpn-cborchik");
                b.setMtu(cfg.mtu);
                b.setBlocking(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    b.setMetered(false);
                }
                try {
                    b.allowFamily(android.system.OsConstants.AF_INET);
                    b.allowFamily(android.system.OsConstants.AF_INET6);
                } catch (Throwable ignored) {
                }
                for (String addr : cfg.addresses) {
                    String[] cidr = splitCidr(addr);
                    if (cidr == null) continue;
                    try { b.addAddress(cidr[0], Integer.parseInt(cidr[1])); }
                    catch (Throwable ignored) { }
                }
                for (String route : cfg.allowedIps) {
                    String[] cidr = splitCidr(route);
                    if (cidr == null) continue;
                    try { b.addRoute(cidr[0], Integer.parseInt(cidr[1])); }
                    catch (Throwable ignored) { }
                }
                // anycast-IP не исключаем из туннеля: наш пакет и так выведен из VPN
                // через addDisallowedApplication, а excludeRoute открывал бы прямой
                // обход туннеля любому приложению (утечка/ослабление kill switch)
                for (String dns : cfg.dns) {
                    String ip = dns.contains("/") ? dns.substring(0, dns.indexOf('/')) : dns;
                    try { b.addDnsServer(ip); } catch (Throwable ignored) { }
                }
                try {
                    b.addDisallowedApplication(getPackageName());
                } catch (Exception ignored) {
                }

                ParcelFileDescriptor t = b.establish();
                if (t == null) throw new IllegalStateException("establish() вернул null");
                int fd = t.detachFd();

                int h;
                boolean adopted = false;
                try {
                    synchronized (nativeLock) {
                        if (gen != runGen || monitorStop) throw new IllegalStateException("остановлено");
                        h = GoBackend.awgTurnOn("warp", fd, ini, getDataDir().getAbsolutePath());
                        adopted = true;
                    }
                } finally {
                    if (!adopted) {
                        // дескриптор уже выдернут из ParcelFileDescriptor — закрываем сами,
                        // иначе после серии реконнектов упираемся в лимит fd и падаем
                        try { ParcelFileDescriptor.adoptFd(fd).close(); } catch (Throwable ignored) { }
                    }
                }
                try { t.close(); } catch (Throwable ignored) { }
                if (h < 0) {
                    try { ParcelFileDescriptor.adoptFd(fd).close(); } catch (Throwable ignored) { }
                    if (r != null) r.close();
                    lastErr = "awgTurnOn код " + h;
                    continue;
                }
                try { protect(GoBackend.awgGetSocketV4(h)); } catch (Throwable e) { AppLog.w(TAG, "protect v4: " + e); }
                try { protect(GoBackend.awgGetSocketV6(h)); } catch (Throwable e) { AppLog.w(TAG, "protect v6: " + e); }
                AppLog.i(TAG, "endpoint " + host + ":" + port + " handle " + h
                        + (r != null ? " via relay " + r.port() : ""));

                long waitMs = Math.min(2200L, Math.max(900L, deadline - System.currentTimeMillis()));
                boolean ok = waitHandshake(h, waitMs, gen);
                if (ok && gen == runGen && !monitorStop) {
                    good = h;
                    goodRelay = r;
                    goodHost = host;
                    goodPort = port;
                    AppLog.i(TAG, "handshake ok on " + host + ":" + port);
                    break;
                }
                AppLog.w(TAG, "no handshake on " + host + ":" + port + ", next");
                synchronized (nativeLock) {
                    // handle ещё не публиковался, поэтому только этот поток мог владеть h
                    try { GoBackend.awgTurnOff(h); } catch (Throwable ignored) { }
                }
                if (r != null) r.close();
                // антибан: пауза перед следующим портом со случайным разбросом —
                // ровный ритм перебора портов сам по себе выдаёт VPN-клиент
                if (gen == runGen && !monitorStop) {
                    try { Thread.sleep(250L + (int) (Math.random() * 550)); }
                    catch (InterruptedException ignored) { }
                }
                if (gen != runGen || monitorStop) throw new IllegalStateException("остановлено");
                } catch (Throwable e) {
                    // оборвались до публикации relay в поле — закрываем сами,
                    // иначе каждый неудачный establish оставляет UDP-сокет и 2 потока
                    if (r != null) r.close();
                    throw e;
                }
            }

            if (good < 0) throw new IllegalStateException(lastErr);
            // публикуем ресурсы только если сессия ещё наша и не остановлена:
            // иначе stopTunnel не увидит handle/relay и они утекут.
            // wakelock/уведомление/broadcast/monitor — под тем же stateLock, что и
            // stopTunnel: иначе стоп между публикацией и acquireWakeLock оставлял
            // вечный WakeLock и слал «подключено» уже после «отключено».
            boolean published = false;
            synchronized (stateLock) {
                if (gen == runGen && !monitorStop) {
                    handle = good;
                    relay = goodRelay;
                    lastGoodPort = goodPort;
                    lastGoodHost = goodHost;
                    lastGoodSig = raw.hashCode();
                    displayEndpoint = goodHost + ":" + goodPort;
                    running = true;
                    Usage.sessionStart(this, displayEndpoint);
                    Usage.noteState(this, true);
                    acquireWakeLock();
                    updateNotification("подключено");
                    broadcast("статус: подключено (warp/amneziawg)");
                    startMonitor(good, gen);
                    published = true;
                }
            }
            if (!published) {
                synchronized (nativeLock) {
                    try { GoBackend.awgTurnOff(good); } catch (Throwable ignored) { }
                }
                if (goodRelay != null) goodRelay.close();
                return;
            }
        } catch (Throwable t) {
            // штатная отмена (стоп/перезапуск) не должна выглядеть как ошибка:
            // в логе это давало десятки "start failed: остановлено" со стектрейсом
            if ("остановлено".equals(t.getMessage())) return;
            synchronized (stateLock) {
                if (gen != runGen || monitorStop) return;
                AppLog.e(TAG, "start failed", t);
                broadcast("ошибка: " + t);
                stopTunnel();
                try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
                stopSelf();
            }
        }
    }

    /** ждём реальный handshake (last_handshake_time_sec > 0), до timeoutMs. */
    private boolean waitHandshake(int h, long timeoutMs, long gen) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end && !monitorStop && gen == runGen) {
            try { Thread.sleep(600); } catch (InterruptedException e) { return false; }
            if (monitorStop || gen != runGen) return false;
            try {
                String cfg;
                synchronized (nativeLock) { cfg = GoBackend.awgGetConfig(h); }
                if (cfg != null && Stats.uapiHandshakeSec(cfg) > 0) return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /**
     * Пары host:port для перебора.
     * Не Cloudflare — только то, что в конфиге (чужие WG-серверы не трогаем).
     * Cloudflare WARP — рабочий endpoint прошлой сессии, затем текущий хост на
     * всех портах (443/53 реже режут, 2408 часто мёртв), затем другие anycast-IP,
     * чтобы пережить блокировку конкретного адреса/домена.
     */
    private static java.util.List<String[]> candidateEndpoints(String ini, int sig, boolean rotateHost) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        String host = endpointHost(ini);
        String cur = endpointPort(ini);
        if (!isCloudflare(ini, host)) {
            out.add(new String[]{host, cur.isEmpty() ? "51820" : cur});
            return out;
        }
        boolean sameCfg = sig != 0 && sig == lastGoodSig;
        java.util.Random rnd = new java.util.Random();

        // ротация anycast-IP выключена: основной хост — из конфига (или прошлый
        // рабочий), но если DNS не сработал и в конфиге остался hostname
        // (awg-go его не резолвит) — падаем на WARP_HOSTS, а не фейлим все попытки.
        if (!rotateHost) {
            java.util.ArrayList<String> hosts = new java.util.ArrayList<>();
            if (sameCfg && lastGoodHost != null && !lastGoodHost.isEmpty() && isIpLiteral(lastGoodHost))
                hosts.add(lastGoodHost);
            if (isIpLiteral(host) && !hosts.contains(host)) hosts.add(host);
            if (hosts.isEmpty()) {
                for (String h2 : WARP_HOSTS) {
                    if (!hosts.contains(h2)) hosts.add(h2);
                }
            }
            // :500 — основной живой порт WARP (проверено на ПК и телефоне):
            // сначала :500, потом :443, потом остальные порты
            java.util.ArrayList<String> restPorts = new java.util.ArrayList<>();
            for (String p : new String[]{cur, "53", "4500", "1701", "2408"}) {
                if (!p.isEmpty() && !p.equals("500") && !p.equals("443") && !restPorts.contains(p)) restPorts.add(p);
            }
            java.util.Collections.shuffle(restPorts, rnd);
            java.util.ArrayList<String> ports = new java.util.ArrayList<>();
            ports.add("500");
            ports.add("443");
            ports.addAll(restPorts);
            if (sameCfg && lastGoodPort != null && !lastGoodPort.isEmpty()) {
                // прошлый рабочий порт — первым
                ports.remove(lastGoodPort);
                ports.add(0, lastGoodPort);
            }
            java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
            for (int hi = 0; hi < hosts.size(); hi++) {
                String h = hosts.get(hi);
                for (String p : ports) {
                    if (out.size() >= 26) return out;
                    if (seen.add(h + ":" + p)) out.add(new String[]{h, p});
                }
            }
            return out;
        }

        // запоминаем рабочий endpoint только для того же конфига: иначе после
        // переключения на другой WARP первые попытки уходят в прошлый сервер.
        // Порядок хостов (кроме основного) и портов перемешивается на каждый
        // коннект: фиксированная последовательность перебора — фингерпринт.
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();

        java.util.List<String> hosts = new java.util.ArrayList<>();
        if (sameCfg && lastGoodHost != null && !lastGoodHost.isEmpty()) hosts.add(lastGoodHost);
        // awg-go не резолвит hostname: если DNS не сработал, host остался строкой —
        // такой endpoint движку бесполезен, сразу идём по anycast-IP
        if (isIpLiteral(host) && !hosts.contains(host)) hosts.add(host);
        java.util.ArrayList<String> rest = new java.util.ArrayList<>();
        for (String h : WARP_HOSTS) {
            if (!hosts.contains(h) && !rest.contains(h)) rest.add(h);
        }
        java.util.Collections.shuffle(rest, rnd);
        hosts.addAll(rest);

        java.util.List<String[]> ordered = new java.util.ArrayList<>();
        java.util.function.BiConsumer<String, String> add = (h, p) -> {
            if (h == null || h.isEmpty() || p == null || p.isEmpty()) return;
            if (ordered.size() >= 26) return;
            if (seen.add(h + ":" + p)) ordered.add(new String[]{h, p});
        };
        String primary = hosts.get(0);
        String goodP = (sameCfg && lastGoodPort != null && !lastGoodPort.isEmpty()) ? lastGoodPort : "";
        if (!goodP.isEmpty()) add.accept(primary, goodP);
        // первая волна: ВСЕ хосты на :500 (живой порт WARP) — успеваем в бюджет
        for (String h : hosts) add.accept(h, "500");
        // вторая волна: все хосты на :443 (реже режут, но бывает жив)
        for (String h : hosts) add.accept(h, "443");
        // третья волна: остальные порты в случайном порядке по хостам
        java.util.ArrayList<String> extra = new java.util.ArrayList<>();
        for (String p : new String[]{goodP, cur, "4500", "1701", "53", "2408"}) {
            if (!p.isEmpty() && !p.equals("500") && !p.equals("443") && !extra.contains(p)) extra.add(p);
        }
        java.util.Collections.shuffle(extra, rnd);
        java.util.ArrayList<String> hostOrder = new java.util.ArrayList<>(hosts);
        if (hostOrder.size() > 1) {
            String first = hostOrder.remove(0);
            java.util.Collections.shuffle(hostOrder, rnd);
            hostOrder.add(0, first);
        }
        for (String p : extra) {
            for (String h : hostOrder) {
                if (ordered.size() >= 26) break;
                add.accept(h, p);
            }
        }
        return ordered;
    }

    private static boolean isIpLiteral(String s) {
        if (s == null || s.isEmpty()) return false;
        if (s.contains(":")) return true;           // IPv6
        if (!s.matches("[0-9.]+")) return false;    // hostname
        String[] parts = s.split("\\.");
        if (parts.length != 4) return false;
        for (String p : parts) {
            try {
                int v = Integer.parseInt(p);
                if (v < 0 || v > 255) return false;
            } catch (Throwable t) {
                return false;
            }
        }
        return true;
    }

    /**
     * Ротацию host'ов делаем только для настоящих Cloudflare-эндпоинтов.
     * Сторонние домены-релеи (llimonix и т.п.) слушают свой хост/порт —
     * подменять их на anycast-IP нельзя, иначе туннель просто не поднимется.
     */
    private static boolean isCloudflare(String ini, String host) {
        if (host == null) return false;
        String h = host.toLowerCase(java.util.Locale.ROOT);
        if (h.contains("cloudflareclient.com")) return true;
        return h.startsWith("162.159.") || h.startsWith("188.114.");
    }

    /** Значение ключа из INI без split: скан по индексам. */
    private static String iniValue(String ini, String key) {
        if (ini == null) return "";
        int len = ini.length();
        int pos = 0;
        while (pos < len) {
            int end = ini.indexOf('\n', pos);
            if (end < 0) end = len;
            int s = pos, e = end;
            while (s < e && ini.charAt(s) <= ' ') s++;
            while (e > s && ini.charAt(e - 1) <= ' ') e--;
            int eq = ini.indexOf('=', s);
            if (eq > s && eq < e) {
                int ks = s, ke = eq;
                while (ks < ke && ini.charAt(ks) <= ' ') ks++;
                while (ke > ks && ini.charAt(ke - 1) <= ' ') ke--;
                if (ke - ks == key.length() && ini.regionMatches(true, ks, key, 0, ke - ks)) {
                    int vs = eq + 1, ve = e;
                    while (vs < ve && ini.charAt(vs) <= ' ') vs++;
                    while (ve > vs && ini.charAt(ve - 1) <= ' ') ve--;
                    return ini.substring(vs, ve);
                }
            }
            pos = end + 1;
        }
        return "";
    }

    private static String endpointPort(String ini) {
        String v = iniValue(ini, "endpoint");
        if (v.isEmpty()) return "";
        int colon = v.lastIndexOf(':');
        if (colon <= 0) return "";
        return v.substring(colon + 1).trim();
    }

    /** Заменяет Endpoint на host:port, не пересобирая остальные строки. */
    private static String withEndpoint(String ini, String host, String port) {
        if (ini == null) return null;
        int len = ini.length();
        int pos = 0;
        while (pos < len) {
            int nl = ini.indexOf('\n', pos);
            int lineEnd = nl < 0 ? len : nl;
            int s = pos, e = lineEnd;
            while (s < e && ini.charAt(s) <= ' ') s++;
            while (e > s && ini.charAt(e - 1) <= ' ') e--;
            int eq = ini.indexOf('=', s);
            if (eq > s && eq < e) {
                int ks = s, ke = eq;
                while (ks < ke && ini.charAt(ks) <= ' ') ks++;
                while (ke > ks && ini.charAt(ke - 1) <= ' ') ke--;
                if (ke - ks == 8 && ini.regionMatches(true, ks, "endpoint", 0, 8)) {
                    // IPv6-литерал в Endpoint обязан быть в скобках: [2606:...]:2408
                    String hostPart = host != null && host.contains(":") && !host.startsWith("[")
                            ? "[" + host + "]" : host;
                    StringBuilder sb = new StringBuilder(ini.length() + 32);
                    sb.append(ini, 0, pos);
                    sb.append("Endpoint = ").append(hostPart).append(':').append(port);
                    sb.append(ini, lineEnd, len);
                    return sb.toString();
                }
            }
            if (nl < 0) break;
            pos = nl + 1;
        }
        return ini;
    }

    /** Endpoint без порта: "1.2.3.4:2408" -> "1.2.3.4", "[::1]:500" -> "::1". */
    private static String endpointHost(String ini) {
        String v = iniValue(ini, "endpoint");
        if (v.isEmpty()) return "";
        if (v.startsWith("[")) {
            int end = v.indexOf(']');
            if (end > 0) return v.substring(1, end);
        }
        int colon = v.lastIndexOf(':');
        return colon > 0 ? v.substring(0, colon) : v;
    }

    /** 3 байта WARP reserved из `Reserved = 1, 2, 3` или base64-строки. */
    private static byte[] reservedBytes(String ini) {
        String v = iniValue(ini, "reserved");
        if (v.isEmpty()) return null;
        if (v.contains(",")) {
            String[] parts = v.split(",");
            if (parts.length < 3) return null;
            byte[] out = new byte[3];
            for (int i = 0; i < 3; i++) {
                out[i] = (byte) parseIntSafe(parts[i].trim(), 0);
            }
            return out;
        }
        try {
            byte[] dec = android.util.Base64.decode(v, android.util.Base64.DEFAULT);
            if (dec.length >= 3) return new byte[]{dec[0], dec[1], dec[2]};
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean isZeroReserved(byte[] r) {
        return r[0] == 0 && r[1] == 0 && r[2] == 0;
    }

    /** Reserved обрабатывает релей — из INI для движка его убираем. */
    private static String stripReserved(String ini) {
        if (ini == null) return null;
        int len = ini.length();
        StringBuilder sb = new StringBuilder(len);
        int pos = 0;
        while (pos < len) {
            int nl = ini.indexOf('\n', pos);
            int lineEnd = nl < 0 ? len : nl;
            int s = pos, e = lineEnd;
            while (s < e && ini.charAt(s) <= ' ') s++;
            while (e > s && ini.charAt(e - 1) <= ' ') e--;
            boolean skip = false;
            int eq = ini.indexOf('=', s);
            if (eq > s && eq < e) {
                int ks = s, ke = eq;
                while (ks < ke && ini.charAt(ks) <= ' ') ks++;
                while (ke > ks && ini.charAt(ke - 1) <= ' ') ke--;
                skip = ke - ks == 8 && ini.regionMatches(true, ks, "reserved", 0, 8);
            }
            if (!skip) {
                sb.append(ini, pos, lineEnd);
                sb.append('\n');
            }
            if (nl < 0) break;
            pos = nl + 1;
        }
        return sb.toString();
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    /**
     * Живая статистика: раз в секунду читаем UAPI (rx/tx/handshake),
     * каждые 5 секунд меряем пинг, обновляем уведомление и UI.
     */
    private void startMonitor(final int h, final long gen) {
        Thread t = new Thread(() -> {
            long prevRx = -1;
            long prevTx = -1;
            long prevAt = 0;
            long hsSeen = -1;
            long hsAt = System.currentTimeMillis();
            long hsRx = -1;
            long hsTx = -1;
            int tick = 0;
            long chkRx = -1;
            long chkTx = -1;
            int deadChecks = 0;
            while (!monitorStop && running && handle == h && gen == runGen) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                if (monitorStop || !running || handle != h || gen != runGen) return;
                Stats.Uapi u;
                try {
                    String cfg;
                    synchronized (nativeLock) {
                        if (monitorStop || !running || handle != h || gen != runGen) return;
                        cfg = GoBackend.awgGetConfig(h);
                    }
                    u = Stats.parseUapi(cfg);
                } catch (Throwable e) {
                    AppLog.w(TAG, "uapi failed: " + e);
                    continue;
                }

                long now = System.currentTimeMillis();
                if (u.handshakeSec != hsSeen) {
                    hsSeen = u.handshakeSec;
                    hsAt = now;
                    hsRx = u.rx;
                    hsTx = u.tx;
                }
                // handshake обязан обновляться (rekey ~2 мин), но только когда есть
                // трафик: на простое WireGuard не пересогласовывает ключи, и старый
                // handshake — норма. Поэтому рестарт лишь если байты текут, а
                // handshake замер >3.5 мин (сервер/сеть умерли).
                boolean traffic = hsRx >= 0 && (u.rx > hsRx || u.tx > hsTx);
                if (u.handshakeSec > 0 && traffic && now - hsAt > HANDSHAKE_STALE_MS) {
                    AppLog.w(TAG, "handshake " + ((now - hsAt) / 1000)
                            + " с не обновлялся — перезапуск");
                    broadcast("статус: переподключение...");
                    String raw = getSharedPreferences(PREFS, MODE_PRIVATE)
                            .getString(KEY_RAW, null);
                    if (!restartTunnel(raw, gen)) {
                        synchronized (stateLock) {
                            if (gen != runGen) return;
                            stopTunnel();
                            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
                            stopSelf();
                        }
                    }
                    return;
                }
                long rxSpeed = -1;
                long txSpeed = -1;
                if (prevRx >= 0 && prevAt > 0 && now > prevAt) {
                    double dt = (now - prevAt) / 1000.0;
                    long drx = u.rx - prevRx;
                    long dtx = u.tx - prevTx;
                    if (drx >= 0) rxSpeed = (long) (drx / dt);
                    if (dtx >= 0) txSpeed = (long) (dtx / dt);
                    // копилка использования VPN: трафик/секунды/календарь/часы
                    Usage.add(this, Math.max(drx, 0L), Math.max(dtx, 0L), dt);
                    if (tick % 30 == 0) Usage.save(this, false);
                }
                prevRx = u.rx;
                prevTx = u.tx;
                prevAt = now;

                if (tick++ % 5 == 0) {
                    // пинг для UI: он идёт напрямую (приложение исключено из VPN)
                    lastPing = Stats.pingTcp("1.1.1.1", 443, 2500);
                    // чёрная дыра: handshake «жив», tx растёт (приложения шлют в tun),
                    // но rx не растёт — ответов из туннеля нет уже 3 проверки (15 с).
                    // Раньше watchdog смотрел на прямой пинг и «тишину за 1 секунду»,
                    // поэтому мёртвый туннель с растущим tx никогда не ловился.
                    if (chkRx >= 0) {
                        if (u.tx > chkTx && u.rx <= chkRx) deadChecks++;
                        else deadChecks = 0;
                    }
                    chkRx = u.rx;
                    chkTx = u.tx;
                    if (deadChecks >= 3) {
                        deadChecks = 0;
                        AppLog.w(TAG, "watchdog: туннель мёртв (tx идёт, rx не растёт) — перезапуск");
                        broadcast("статус: туннель не отвечает, переподключаюсь...");
                        String rawCfg = getSharedPreferences(PREFS, MODE_PRIVATE)
                                .getString(KEY_RAW, null);
                        if (gen != runGen) return;
                        boolean giveUp = watchdogRestarts >= 1;
                        if (!giveUp) watchdogRestarts++;
                        if (giveUp || !restartTunnel(rawCfg, gen)) {
                            synchronized (stateLock) {
                                if (gen != runGen) return;
                                AppLog.w(TAG, giveUp
                                        ? "watchdog: лимит рестартов исчерпан, выключаю VPN"
                                        : "watchdog: перезапуск не удался, выключаю VPN");
                                broadcast("статус: туннель мёртв — VPN выключен, интернет напрямую");
                                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                        .putBoolean(KEY_WANT, false).apply();
                                stopTunnel();
                                try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
                                stopSelf();
                            }
                        }
                        return;
                    }
                }

                // пока шёл pingTcp (до 2.5 с), туннель могли остановить: запоздалый
                // stats-broadcast после ignoreBroadcastsUntil=+500мс снова зажигал
                // в UI «Подключено» на уже выключенном сервисе
                if (monitorStop || !running || handle != h || gen != runGen) return;
                // уведомление обновляем раз в 4 с (UI-статистика идёт каждый тик):
                // вдвое меньше IPC/перерисовок системного NotificationManager
                if (tick % 4 == 0) {
                    updateNotification(Stats.line(rxSpeed, txSpeed, lastPing));
                }
                String shownEndpoint = displayEndpoint.isEmpty() ? u.endpoint : displayEndpoint;
                broadcastStats(rxSpeed, txSpeed, lastPing, u.rx, u.tx, u.handshakeSec, shownEndpoint);

                if (tick % 30 == 0) {
                    AppLog.i(TAG, "uapi: " + (u.rx + "/" + u.tx + " hs=" + u.handshakeSec + " " + shownEndpoint));
                }
            }
        }, "awg-monitor");
        t.setDaemon(true);
        t.start();
    }

    private void broadcastStats(long rx, long tx, long ping, long rxTotal, long txTotal,
                                long hsSec, String endpoint) {
        Intent i = new Intent(MainActivity.ACTION_STATS);
        i.setPackage(getPackageName());
        i.putExtra(MainActivity.EXTRA_RX, rx);
        i.putExtra(MainActivity.EXTRA_TX, tx);
        i.putExtra(MainActivity.EXTRA_PING, ping);
        i.putExtra(MainActivity.EXTRA_RX_TOTAL, rxTotal);
        i.putExtra(MainActivity.EXTRA_TX_TOTAL, txTotal);
        i.putExtra(MainActivity.EXTRA_HS, hsSec);
        i.putExtra(MainActivity.EXTRA_SRC, MainActivity.SRC_WARP);
        if (endpoint != null && !endpoint.isEmpty()) {
            i.putExtra(MainActivity.EXTRA_PEER, endpoint);
        }
        sendBroadcast(i);
    }

    /** удерживаем CPU пробуждённым, пока туннель жив — иначе Doze убьёт соединение. */
    private void acquireWakeLock() {
        if (wakeLock != null) return;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CPLite:WarpTunnel");
                wakeLock.setReferenceCounted(false);
                // без таймаута: 10-минутный таймер истекал, поле оставалось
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

    private void stopTunnel() {
        stopTunnel(false);
    }

    /** silent=true — внутренний перезапуск: UI не должен видеть «отключено». */
    private void stopTunnel(boolean silent) {
        synchronized (stateLock) {
            // сбрасываем копилку использования (и сохраняем её в prefs)
            Usage.noteState(this, false);
            Usage.save(this, true);
            monitorStop = true;
            releaseWakeLock();
            // отменяем только свою сессию: если сервис уже пересоздан и живёт новый
            // запуск, старый onDestroy не имеет права его убивать
            long mine = myGen;
            myGen = 0;
            boolean was = running || mine != 0;
            if (mine != 0 && mine == runGen) runGen++;
            running = false;
            WarpRelay r = relay;
            relay = null;
            displayEndpoint = "";
            if (r != null) r.close();
            final int h = handle;
            handle = -1;
            if (h >= 0) {
                // awgTurnOff может залипнуть на сети — не держим main thread
                stopExec.execute(() -> {
                    synchronized (nativeLock) {
                        try { GoBackend.awgTurnOff(h); } catch (Throwable ignored) { }
                    }
                });
            }
            // сам TUN отдаётся awgTurnOn и закрывается внутри awgTurnOff — отдельно не трогаем
            if (was && !silent) broadcast("статус: отключено");
        }
    }

    /** Дождаться, пока stopExec выполнит все поставленные в очередь awgTurnOff,
     *  прежде чем делать новый awgTurnOn (общий libam-go). Вызывать НЕ под nativeLock. */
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

    @Override
    public void onRevoke() {
        AppLog.w(TAG, "VPN отозван (другой VPN или системные настройки)");
        stopTunnel();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        AppLog.i(TAG, "сервис уничтожен");
        if (netCallback != null) {
            try {
                ConnectivityManager cm = getSystemService(ConnectivityManager.class);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
            } catch (Throwable ignored) {
            }
            netCallback = null;
        }
        stopTunnel();
        super.onDestroy();
    }

    /**
     * awg-go (UAPI) не умеет резолвить hostname в Endpoint — только IP:port.
     * Меняем `Endpoint = host:port` на `Endpoint = <resolved-ip>:port`.
     */
    private static String resolveEndpoint(String raw) {
        int len = raw.length();
        StringBuilder sb = new StringBuilder(len + 8);
        int pos = 0;
        while (pos < len) {
            int nl = raw.indexOf('\n', pos);
            int lineEnd = nl < 0 ? len : nl;
            String line = raw.substring(pos, lineEnd);
            String t = line.trim();
            int eq = t.indexOf('=');
            if (eq > 0 && t.substring(0, eq).trim().equalsIgnoreCase("endpoint")) {
                String val = t.substring(eq + 1).trim();
                String host = val;
                String port = "";
                if (val.startsWith("[")) {
                    int end = val.indexOf(']');
                    if (end > 0) {
                        host = val.substring(1, end);
                        if (end + 1 < val.length()) port = val.substring(end + 1);
                    }
                } else {
                    int colon = val.lastIndexOf(':');
                    if (colon > 0) {
                        host = val.substring(0, colon);
                        port = val.substring(colon);
                    }
                }
                try {
                    java.net.InetAddress pick = null;
                    java.net.InetAddress[] all = java.net.InetAddress.getAllByName(host);
                    for (java.net.InetAddress a : all) {
                        if (a instanceof java.net.Inet4Address) { pick = a; break; }
                    }
                    if (pick == null && all.length > 0) pick = all[0];
                    if (pick != null) {
                        String ip = pick.getHostAddress();
                        String out = ip.contains(":") ? "[" + ip + "]" : ip;
                        line = "Endpoint = " + out + port;
                    }
                } catch (Exception ignored) {
                }
            }
            sb.append(line);
            if (nl >= 0) sb.append('\n');
            if (nl < 0) break;
            pos = lineEnd + 1;
        }
        return sb.toString();
    }

    /** "172.16.0.2/32" -> {"172.16.0.2","32"}; "1.2.3.4" -> {"1.2.3.4","32"} */
    private static String[] splitCidr(String s) {        try {
            int slash = s.indexOf('/');
            if (slash >= 0) {
                return new String[]{s.substring(0, slash), s.substring(slash + 1)};
            }
            int prefix = s.contains(":") ? 128 : 32;
            return new String[]{s, String.valueOf(prefix)};
        } catch (Exception e) {
            return null;
        }
    }

    private void broadcast(String msg) {
        lastStatus = msg;
        Intent i = new Intent(MainActivity.ACTION_STATE);
        i.setPackage(getPackageName());
        i.putExtra(MainActivity.EXTRA_MSG, msg);
        i.putExtra(MainActivity.EXTRA_SRC, MainActivity.SRC_WARP);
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
        b.setContentTitle("vpn-cborchik · WARP")
                .setContentText(line2 == null ? line1 : line1 + "   " + line2)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false);
        return b.build();
    }
}
