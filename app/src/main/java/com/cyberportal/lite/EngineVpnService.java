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
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import gfvpnclient.ClientConfig;
import gfvpnclient.ClientResult;
import gfvpnclient.Gfvpnclient;
import gfvpnclient.NodeInfoCallback;
import gfvpnclient.StatusCallback;
import go.Seq;
import io.github.romanvht.byedpi.core.TProxyService;

/**
 * Подключение к серверам КИБЕРПОРТАЛ через их же движок libgojni.so.
 * VpnService TUN -> hev-socks5-tunnel -> 127.0.0.1:<port из Gfvpnclient.start()>.
 */
public class EngineVpnService extends VpnService {

    public static final String ACTION_START = "com.cyberportal.lite.ENGINE_START";
    public static final String ACTION_STOP = "com.cyberportal.lite.ENGINE_STOP";
    public static final String EXTRA_SELECTION = "selection";
    public static final String EXTRA_TRANSPORT = "transport";

    private static final String TAG = "CPLite/Engine";
    private static final String CHANNEL = "cplite_vpn";
    private static final int NOTIF_ID = 1003;

    private static final String TUN_ADDR = "198.18.0.1";
    private static final int TUN_PREFIX = 32;
    private static final String TUN_ADDR6 = "fc00::1";
    private static final int TUN_PREFIX6 = 128;
    private static final int MTU = 8500;

    private static volatile boolean running;
    private static volatile String lastStatus = "";

    private ParcelFileDescriptor tun;
    private Thread worker;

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
        if (ACTION_STOP.equals(action)) {
            stopAll();
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(NOTIF_ID, notification("подключение..."));

        final String selection = intent == null ? null : intent.getStringExtra(EXTRA_SELECTION);
        final String transport = intent == null ? null : intent.getStringExtra(EXTRA_TRANSPORT);

        worker = new Thread(() -> runEngine(selection, transport), "engine-tunnel");
        worker.start();
        return START_STICKY;
    }

    private void runEngine(String selection, String transport) {
        try {
            Builder b = new Builder();
            b.setSession("КИБЕРПОРТАЛ LITE");
            b.setBlocking(false);
            b.setMtu(MTU);
            b.addAddress(TUN_ADDR, TUN_PREFIX);
            b.addRoute("0.0.0.0", 0);
            b.addDnsServer("198.18.0.2");
            b.addDnsServer("1.1.1.1");
            b.addAddress(TUN_ADDR6, TUN_PREFIX6);
            b.addRoute("::", 0);
            b.addDnsServer("2606:4700:4700::1111");
            try {
                b.addDisallowedApplication(getPackageName());
            } catch (Exception ignored) {
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                b.setMetered(false);
            }
            tun = b.establish();
            if (tun == null) throw new IllegalStateException("establish() вернул null");

            Seq.setContext(getApplicationContext());
            Gfvpnclient.setStatusCallback(new StatusCallback() {
                @Override
                public void onStatusUpdate(String status, String detail) {
                    String msg = status == null ? "" : status;
                    if (detail != null && !detail.isEmpty()) msg = msg + " | " + detail;
                    lastStatus = msg;
                    Log.i(TAG, "status: " + msg);
                    broadcast("статус: " + msg);
                }
            });
            Gfvpnclient.setNodeInfoCallback(new NodeInfoCallback() {
                @Override
                public void onNodeInfoUpdate(long id, String a, String b2, String c, String d, String e) {
                    Log.i(TAG, "node " + id + ": " + a + " " + b2 + " " + c + " " + d + " " + e);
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
            ClientResult res = Gfvpnclient.start(cfg);
            Exception err = res == null ? new IllegalStateException("start() вернул null") : res.getError();
            if (err != null) {
                broadcast("движок: ошибка " + err.getMessage());
                Log.e(TAG, "engine error", err);
                stopAll();
                try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
                stopSelf();
                return;
            }

            int port = (int) res.getPort();
            Log.i(TAG, "engine port " + port);
            if (port <= 0) throw new IllegalStateException("движок не дал socks-порт");

            File hev = new File(getCacheDir(), "cplite-engine.yaml");
            write(hev, hevConfig(port));
            TProxyService.TProxyStartService(hev.getAbsolutePath(), tun.getFd());

            running = true;
            updateNotification("подключено");
            broadcast("статус: подключено (сервера КИБЕРПОРТАЛ, порт " + port + ")");
        } catch (Throwable t) {
            Log.e(TAG, "start failed", t);
            broadcast("ошибка: " + t);
            stopAll();
            try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Throwable ignored) { }
            stopSelf();
        }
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

    private void stopAll() {
        boolean was = running;
        running = false;
        try {
            TProxyService.TProxyStopService();
        } catch (Throwable ignored) {
        }
        try {
            Gfvpnclient.stop();
        } catch (Throwable ignored) {
        }
        try {
            if (tun != null) tun.close();
        } catch (Throwable ignored) {
        }
        tun = null;
        if (was) broadcast("статус: отключено");
    }

    @Override
    public void onRevoke() {
        stopAll();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopAll();
        super.onDestroy();
    }

    private String clientId() {
        SharedPreferences sp = getSharedPreferences("cyberportal_lite", MODE_PRIVATE);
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
        return b.setContentTitle("КИБЕРПОРТАЛ LITE")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    private static void write(File f, String s) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }
}
