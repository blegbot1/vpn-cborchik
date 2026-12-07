package io.github.romanvht.byedpi.core;

/**
 * JNI bridge for libhev-socks5-tunnel.so.
 * The shared object registers its natives against this exact class name
 * (io/github/romanvht/byedpi/core/TProxyService) inside JNI_OnLoad, so this
 * package/name and the native signatures must not change.
 */
public final class TProxyService {
    static {
        System.loadLibrary("hev-socks5-tunnel");
    }

    private TProxyService() {
    }

    public static native void TProxyStartService(String configPath, int fd);

    public static native void TProxyStopService();

    public static native long[] TProxyGetStats();
}
