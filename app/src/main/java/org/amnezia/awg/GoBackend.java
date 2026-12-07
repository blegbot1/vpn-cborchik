package org.amnezia.awg;

/**
 * JNI-биндинги к libam-go.so (AmneziaWG userspace, форк wireguard-go).
 * Один и тот же бэкенд держит и обычный WireGuard, и AmneziaWG-ключи
 * (Jc/Jmin/Jmax/S1..S4/H1..H4/I1..I5).
 */
public abstract class GoBackend {

    static {
        // am-go может зависеть от am / am-quick (QuickJS для I1..I5),
        // поэтому грузим их первыми, ошибки глотаем.
        try { System.loadLibrary("am"); } catch (Throwable ignored) { }
        try { System.loadLibrary("am-quick"); } catch (Throwable ignored) { }
        System.loadLibrary("am-go");
    }

    public static native String awgGetConfig(int handle);

    public static native int awgGetSocketV4(int handle);

    public static native int awgGetSocketV6(int handle);

    public static native void awgSetTelegramTransparent(int handle);

    public static native void awgTurnOff(int handle);

    /**
     * @param name     имя туннеля
     * @param tunFd    fd из VpnService.establish().detachFd()
     * @param config   INI: [Interface] + [Peer] (с AWG-ключами, если есть)
     * @param dataDir  getDataDir().getAbsolutePath()
     * @return handle (>= 0) или отрицательный код ошибки
     */
    public static native int awgTurnOn(String name, int tunFd, String config, String dataDir);

    public static native int awgUpdateTunnelPeers(int handle, String config);

    public static native String awgVersion();
}
