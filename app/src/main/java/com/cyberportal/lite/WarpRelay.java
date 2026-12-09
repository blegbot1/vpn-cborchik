package com.cyberportal.lite;

import android.net.VpnService;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;

/**
 * UDP-релей для Cloudflare WARP.
 *
 * WARP — обычный WireGuard, но байты 1..3 заголовка (по спеке reserved, всегда нули)
 * Cloudflare использует как 3-байтовый routing-tag из config.client_id. Штатный
 * amneziawg-go эти байты не умеет: шлёт нули и отбрасывает ответы с ненулевым
 * тегом (для него это «неизвестный тип пакета»).
 *
 * Решение — локальный релей: движок смотрит Endpoint на 127.0.0.1:port, релей
 * подставляет reserved в исходящие пакеты и обнуляет его во входящих.
 * Работает с любым WireGuard-движком, ничего не патчим в .so.
 *
 *   engine --(reserved=0)--> relay --(reserved=tag)--> Cloudflare
 *   engine <--(reserved=0)-- relay <--(reserved=tag)-- Cloudflare
 */
final class WarpRelay {

    private static final String TAG = "CPLite/WarpRelay";

    private final DatagramSocket local;
    private final DatagramSocket remote;
    private final InetSocketAddress target;
    private final byte r0, r1, r2;

    private volatile boolean running = true;
    private volatile SocketAddress client;
    private Thread upThread;
    private Thread downThread;

    static WarpRelay start(VpnService service, String host, int port, byte[] reserved)
            throws Exception {
        WarpRelay relay = new WarpRelay(service, host, port, reserved);
        relay.upThread = new Thread(relay::pumpUp, "warp-relay-up");
        relay.downThread = new Thread(relay::pumpDown, "warp-relay-down");
        relay.upThread.start();
        relay.downThread.start();
        AppLog.i(TAG, "relay 127.0.0.1:" + relay.port() + " -> " + host + ":" + port);
        return relay;
    }

    private WarpRelay(VpnService service, String host, int port, byte[] reserved) throws Exception {
        r0 = reserved.length > 0 ? reserved[0] : 0;
        r1 = reserved.length > 1 ? reserved[1] : 0;
        r2 = reserved.length > 2 ? reserved[2] : 0;

        target = new InetSocketAddress(InetAddress.getByName(host), port);
        local = new DatagramSocket(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
        local.setSoTimeout(800);
        remote = new DatagramSocket();
        remote.setSoTimeout(800);
        try {
            service.protect(remote);
        } catch (Throwable e) {
            AppLog.w(TAG, "protect relay socket: " + e);
        }
        sendDecoys();
    }

    /**
     * «Запретка» для UDP: перед handshake кидаем несколько случайных датаграмм
     * с чужим long-header. Сервер их игнорирует, а flow-DPI не видит чистую
     * сигнатуру WireGuard (короткая посылка фикс. размера с type=1).
     */
    private void sendDecoys() {
        try {
            java.util.Random rnd = new java.util.Random();
            for (int i = 0; i < 6; i++) {
                int n = 48 + rnd.nextInt(1100);
                byte[] b = new byte[n];
                rnd.nextBytes(b);
                b[0] = (byte) (0xC0 | (rnd.nextInt() & 0x0F));
                remote.send(new DatagramPacket(b, n, target));
            }
        } catch (Throwable t) {
            AppLog.w(TAG, "decoys: " + t);
        }
    }

    int port() {
        return local.getLocalPort();
    }

    void close() {
        running = false;
        try { local.close(); } catch (Throwable ignored) { }
        try { remote.close(); } catch (Throwable ignored) { }
        if (upThread != null) upThread.interrupt();
        if (downThread != null) downThread.interrupt();
    }

    private void pumpUp() {
        byte[] buf = new byte[65535];
        while (running) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                local.receive(p);
                // слушаем только loopback: иначе локальный UDP могли подсунуть
                if (!p.getAddress().isLoopbackAddress()) continue;
                // клиент (движок) фиксируется на первом отправителе: иначе любое
                // локальное приложение могло перехватить нисходящий поток,
                // послав пакет на этот порт
                SocketAddress from = p.getSocketAddress();
                if (client == null) client = from;
                else if (!client.equals(from)) continue;
                int n = p.getLength();
                if (n >= 4 && buf[0] >= 1 && buf[0] <= 4) {
                    buf[1] = r0;
                    buf[2] = r1;
                    buf[3] = r2;
                }
                remote.send(new DatagramPacket(buf, n, target));
            } catch (SocketTimeoutException ignored) {
            } catch (Throwable t) {
                if (running) AppLog.w(TAG, "up: " + t);
                return;
            }
        }
    }

    private void pumpDown() {
        byte[] buf = new byte[65535];
        while (running) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                remote.receive(p);
                // отбрасываем пакеты не от целевого WARP-эндпоинта
                SocketAddress src = p.getSocketAddress();
                if (!(src instanceof InetSocketAddress)) continue;
                InetAddress srcAddr = ((InetSocketAddress) src).getAddress();
                if (srcAddr == null || !srcAddr.equals(target.getAddress())) continue;
                SocketAddress dst = client;
                if (dst == null) continue;
                int n = p.getLength();
                if (n >= 4) {
                    buf[1] = 0;
                    buf[2] = 0;
                    buf[3] = 0;
                }
                local.send(new DatagramPacket(buf, n, dst));
            } catch (SocketTimeoutException ignored) {
            } catch (Throwable t) {
                if (running) AppLog.w(TAG, "down: " + t);
                return;
            }
        }
    }
}
