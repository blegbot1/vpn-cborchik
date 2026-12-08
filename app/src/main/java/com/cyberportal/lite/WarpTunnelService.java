package com.cyberportal.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import org.amnezia.awg.GoBackend;

/**
 * Ручной WARP / WireGuard / AmneziaWG через libam-go.so.
 * VpnService TUN -> awg-go (awgTurnOn) -> сервер.
 */
public class WarpTunnelService extends VpnService {

    public static final String ACTION_START = "com.cyberportal.lite.WARP_START";
    public static final String ACTION_STOP = "com.cyberportal.lite.WARP_STOP";
    public static final String EXTRA_RAW = "raw";

    private static final String TAG = "CPLite/Warp";
    private static final String CHANNEL = "cplite_vpn";
    private static final int NOTIF_ID = 1002;

    private static volatile boolean running;
    private static volatile String lastStatus = "";

    private Thread worker;
    private ParcelFileDescriptor tun;
    private volatile int handle = -1;
    /** сериализует все нативные вызовы awg (turnOn/getConfig/turnOff) — иначе use-after-free. */
    private final Object nativeLock = new Object();
    private volatile boolean monitorStop;
    private volatile long lastPing = -1;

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
        if (ACTION_STOP.equals(action) || intent == null) {
            stopTunnel();
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            stopSelf();
            return START_NOT_STICKY;
        }

        // повторный старт поверх активного туннеля — сначала снять старый
        if (running) {
            stopTunnel();
        }
        monitorStop = false;

        startForeground(NOTIF_ID, notification("подключение..."));

        final String raw = intent.getStringExtra(EXTRA_RAW);
        if (raw == null || raw.trim().isEmpty()) {
            // нет конфига — берём встроенный WARP-пример
            String def = loadDefault();
            if (def == null) {
                broadcast("статус: пустой конфиг");
                stopSelf();
                return START_NOT_STICKY;
            }
            worker = new Thread(() -> runTunnel(def), "awg-tunnel");
            worker.start();
            return START_NOT_STICKY;
        }

        worker = new Thread(() -> runTunnel(raw), "awg-tunnel");
        worker.start();
        return START_NOT_STICKY;
    }

    private String loadDefault() {
        try (java.io.InputStream in = getAssets().open("warp_test.conf")) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    private void runTunnel(String raw) {
        try {
            WarpConfig cfg = WarpConfig.parse(raw);
            Log.i(TAG, "awg version " + GoBackend.awgVersion());

            String base = resolveEndpoint(cfg.raw);
            String[] ports = candidatePorts(base);
            int good = -1;
            String lastErr = "нет ответа от сервера (handshake)";

            for (String port : ports) {
                if (monitorStop) throw new IllegalStateException("остановлено");
                String ini = withPort(base, port);
                broadcast("статус: подключение (порт " + port + ")...");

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
                    if (cidr != null) b.addAddress(cidr[0], Integer.parseInt(cidr[1]));
                }
                for (String route : cfg.allowedIps) {
                    String[] cidr = splitCidr(route);
                    if (cidr != null) b.addRoute(cidr[0], Integer.parseInt(cidr[1]));
                }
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
                synchronized (nativeLock) {
                    if (monitorStop) throw new IllegalStateException("остановлено");
                    h = GoBackend.awgTurnOn("warp", fd, ini, getDataDir().getAbsolutePath());
                }
                try { t.close(); } catch (Throwable ignored) { }
                if (h < 0) {
                    try { ParcelFileDescriptor.adoptFd(fd).close(); } catch (Throwable ignored) { }
                    lastErr = "awgTurnOn код " + h;
                    continue;
                }
                try { protect(GoBackend.awgGetSocketV4(h)); } catch (Throwable e) { Log.w(TAG, "protect v4: " + e); }
                try { protect(GoBackend.awgGetSocketV6(h)); } catch (Throwable e) { Log.w(TAG, "protect v6: " + e); }
                Log.i(TAG, "endpoint port " + port + " handle " + h);

                if (waitHandshake(h, 6000)) {
                    good = h;
                    Log.i(TAG, "handshake ok on port " + port);
                    break;
                }
                Log.w(TAG, "no handshake on port " + port + ", next");
                synchronized (nativeLock) {
                    // если stopTunnel уже выключил туннель — второй turnOff = SIGSEGV
                    if (!monitorStop) {
                        try { GoBackend.awgTurnOff(h); } catch (Throwable ignored) { }
                    }
                }
            }

            if (good < 0) throw new IllegalStateException(lastErr);

            handle = good;
            running = true;
            updateNotification("подключено");
            broadcast("статус: подключено (warp/amneziawg)");
            startMonitor(good);
        } catch (Throwable t) {
            Log.e(TAG, "start failed", t);
            broadcast("ошибка: " + t);
            stopTunnel();
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            stopSelf();
        }
    }

    /** ждём реальный handshake (last_handshake_time_sec > 0), до timeoutMs. */
    private boolean waitHandshake(int h, long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end && !monitorStop) {
            try { Thread.sleep(700); } catch (InterruptedException e) { return false; }
            if (monitorStop) return false;
            try {
                String cfg;
                synchronized (nativeLock) { cfg = GoBackend.awgGetConfig(h); }
                if (cfg != null && handshakeSec(cfg) > 0) return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static long handshakeSec(String uapi) {
        for (String line : uapi.split("\n")) {
            if (line.startsWith("last_handshake_time_sec=")) {
                try { return Long.parseLong(line.substring(line.indexOf('=') + 1).trim()); }
                catch (Throwable ignored) { return 0; }
            }
        }
        return 0;
    }

    /** порты для перебора: текущий из конфига + стандартные WARP-порты. */
    private static String[] candidatePorts(String ini) {
        String cur = endpointPort(ini);
        boolean cloudflare = ini.toLowerCase(java.util.Locale.ROOT).contains("cloudflareclient.com")
                || ini.contains("162.159.192.");
        if (!cloudflare) return new String[]{cur.isEmpty() ? "51820" : cur};
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        if (!cur.isEmpty()) set.add(cur);
        for (String p : new String[]{"2408", "500", "1701", "4500"}) set.add(p);
        return set.toArray(new String[0]);
    }

    private static String endpointPort(String ini) {
        for (String line : ini.split("\n")) {
            String t = line.trim();
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            if (!t.substring(0, eq).trim().equalsIgnoreCase("endpoint")) continue;
            String v = t.substring(eq + 1).trim();
            int colon = v.lastIndexOf(':');
            if (colon > 0) return v.substring(colon + 1).trim();
        }
        return "";
    }

    private static String withPort(String ini, String port) {
        String[] lines = ini.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            if (!t.substring(0, eq).trim().equalsIgnoreCase("endpoint")) continue;
            String v = t.substring(eq + 1).trim();
            String host = v;
            if (v.startsWith("[")) {
                int end = v.indexOf(']');
                if (end > 0) host = v.substring(0, end + 1);
            } else {
                int colon = v.lastIndexOf(':');
                if (colon > 0) host = v.substring(0, colon);
            }
            lines[i] = "Endpoint = " + host + ":" + port;
            break;
        }
        return String.join("\n", lines);
    }

    /**
     * Живая статистика: раз в секунду читаем UAPI (rx/tx/handshake),
     * каждые 5 секунд меряем пинг, обновляем уведомление и UI.
     */
    private void startMonitor(final int h) {
        monitorStop = false;
        Thread t = new Thread(() -> {
            long prevRx = -1;
            long prevTx = -1;
            long prevAt = 0;
            int tick = 0;
            while (!monitorStop && running && handle == h) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                if (monitorStop || !running || handle != h) return;
                Stats.Uapi u;
                try {
                    String cfg;
                    synchronized (nativeLock) {
                        if (monitorStop || !running || handle != h) return;
                        cfg = GoBackend.awgGetConfig(h);
                    }
                    u = Stats.parseUapi(cfg);
                } catch (Throwable e) {
                    Log.w(TAG, "uapi failed: " + e);
                    continue;
                }

                long now = System.currentTimeMillis();
                long rxSpeed = -1;
                long txSpeed = -1;
                if (prevRx >= 0 && prevAt > 0 && now > prevAt) {
                    double dt = (now - prevAt) / 1000.0;
                    long drx = u.rx - prevRx;
                    long dtx = u.tx - prevTx;
                    if (drx >= 0) rxSpeed = (long) (drx / dt);
                    if (dtx >= 0) txSpeed = (long) (dtx / dt);
                }
                prevRx = u.rx;
                prevTx = u.tx;
                prevAt = now;

                if (tick++ % 5 == 0) {
                    lastPing = Stats.pingTcp("1.1.1.1", 443, 2500);
                }

                if (tick % 2 == 0) {
                    updateNotification(Stats.line(rxSpeed, txSpeed, lastPing));
                }
                broadcastStats(rxSpeed, txSpeed, lastPing, u.rx, u.tx, u.handshakeSec, u.endpoint);

                if (tick % 30 == 0) {
                    Log.i(TAG, "uapi: " + (u.rx + "/" + u.tx + " hs=" + u.handshakeSec + " " + u.endpoint));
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
        if (endpoint != null && !endpoint.isEmpty()) {
            i.putExtra(MainActivity.EXTRA_PEER, endpoint);
        }
        sendBroadcast(i);
    }

    private void stopTunnel() {
        monitorStop = true;
        running = false;
        int h = handle;
        handle = -1;
        synchronized (nativeLock) {
            try {
                if (h >= 0) GoBackend.awgTurnOff(h);
            } catch (Throwable ignored) {
            }
        }
        try {
            if (tun != null) tun.close();
        } catch (Throwable ignored) {
        }
        tun = null;
        broadcast("статус: отключено");
    }

    @Override
    public void onRevoke() {
        stopTunnel();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopTunnel();
        super.onDestroy();
    }

    /**
     * awg-go (UAPI) не умеет резолвить hostname в Endpoint — только IP:port.
     * Меняем `Endpoint = host:port` на `Endpoint = <resolved-ip>:port`.
     */
    private static String resolveEndpoint(String raw) {
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (t.isEmpty()) continue;
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            if (!t.substring(0, eq).trim().equalsIgnoreCase("endpoint")) continue;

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
                for (java.net.InetAddress a : java.net.InetAddress.getAllByName(host)) {
                    if (a instanceof java.net.Inet4Address) { pick = a; break; }
                }
                if (pick == null) {
                    java.net.InetAddress[] all = java.net.InetAddress.getAllByName(host);
                    if (all.length > 0) pick = all[0];
                }
                if (pick != null) {
                    String ip = pick.getHostAddress();
                    String out = ip.contains(":") ? "[" + ip + "]" : ip;
                    lines[i] = "Endpoint = " + out + port;
                }
            } catch (Exception ignored) {
            }
        }
        return String.join("\n", lines);
    }

    /** "172.16.0.2/32" -> {"172.16.0.2","32"}; "1.2.3.4" -> {"1.2.3.4","32"} */
    private static String[] splitCidr(String s) {
        try {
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
