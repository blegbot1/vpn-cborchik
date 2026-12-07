package gfvpnclient;

import go.Seq;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public abstract class Gfvpnclient {
    public static final String ErrNoNodesForFiltersMsg = "no nodes available for the selected filters";
    public static final String ServerSelectionModeAuto = "auto";
    public static final String ServerSelectionModePerformance = "performance";
    public static final String ServerSelectionModeReliability = "reliability";
    public static final String ServerSelectionModeWhitelistRU = "whitelist-ru";
    public static final String StatusAllConnectionsActive = "All connections active";
    public static final String StatusConnecting = "Connecting...";
    public static final String StatusConnectionLost = "Connection lost, reconnecting...";

    public static final class proxyCaptchaCallback implements Seq.Proxy, CaptchaCallback {
        private final int refnum;

        public proxyCaptchaCallback(int i) {
            this.refnum = i;
            Seq.trackGoRef(i, this);
        }

        @Override // go.Seq.GoObject
        public final int incRefnum() {
            Seq.incGoRef(this.refnum, this);
            return this.refnum;
        }

        @Override // gfvpnclient.CaptchaCallback
        public native void onCaptchaRequired(String str);

        @Override // gfvpnclient.CaptchaCallback
        public native void onCaptchaResolved();
    }

    public static final class proxyConfigUpdateCallback implements Seq.Proxy, ConfigUpdateCallback {
        private final int refnum;

        public proxyConfigUpdateCallback(int i) {
            this.refnum = i;
            Seq.trackGoRef(i, this);
        }

        @Override // go.Seq.GoObject
        public final int incRefnum() {
            Seq.incGoRef(this.refnum, this);
            return this.refnum;
        }

        @Override // gfvpnclient.ConfigUpdateCallback
        public native void onConfigUpdated();
    }

    public static final class proxyNetworkDNSCallback implements Seq.Proxy, NetworkDNSCallback {
        private final int refnum;

        public proxyNetworkDNSCallback(int i) {
            this.refnum = i;
            Seq.trackGoRef(i, this);
        }

        @Override // gfvpnclient.NetworkDNSCallback
        public native String getNetworkDNSServers();

        @Override // go.Seq.GoObject
        public final int incRefnum() {
            Seq.incGoRef(this.refnum, this);
            return this.refnum;
        }
    }

    public static final class proxyNodeInfoCallback implements Seq.Proxy, NodeInfoCallback {
        private final int refnum;

        public proxyNodeInfoCallback(int i) {
            this.refnum = i;
            Seq.trackGoRef(i, this);
        }

        @Override // go.Seq.GoObject
        public final int incRefnum() {
            Seq.incGoRef(this.refnum, this);
            return this.refnum;
        }

        @Override // gfvpnclient.NodeInfoCallback
        public native void onNodeInfoUpdate(long j, String str, String str2, String str3, String str4, String str5);
    }

    public static final class proxyStatusCallback implements Seq.Proxy, StatusCallback {
        private final int refnum;

        public proxyStatusCallback(int i) {
            this.refnum = i;
            Seq.trackGoRef(i, this);
        }

        @Override // go.Seq.GoObject
        public final int incRefnum() {
            Seq.incGoRef(this.refnum, this);
            return this.refnum;
        }

        @Override // gfvpnclient.StatusCallback
        public native void onStatusUpdate(String str, String str2);
    }

    static {
        Seq.touch();
        _init();
    }

    private Gfvpnclient() {
    }

    private static native void _init();

    public static native void clearSplitTunnel();

    public static native int getActiveConnectionCount();

    public static native Exception getErrNoNodesForFilters();

    public static native String getServerSelectionOptionsJSON(String str);

    public static native boolean isSplitTunnelEnabled();

    public static native void loadSplitTunnelLists(String str);

    public static native void networkChanged();

    public static native IEPControllersManager newIEPControllersManager(long j);

    public static native Node newNode(String str, String str2, long j, long j7, byte[] bArr, String str3);

    public static native VPNClientsManager newVPNClientsManager(long j);

    public static native SocksCredentials sessionSocksCredentials();

    public static native void setCaptchaCallback(CaptchaCallback captchaCallback);

    public static native void setConfigUpdateCallback(ConfigUpdateCallback configUpdateCallback);

    public static native void setErrNoNodesForFilters(Exception exc);

    public static native void setNetworkDNSCallback(NetworkDNSCallback networkDNSCallback);

    public static native void setNodeInfoCallback(NodeInfoCallback nodeInfoCallback);

    public static native void setSplitTunnelEnabled(boolean z7);

    public static native void setStatusCallback(StatusCallback statusCallback);

    public static native boolean simulateConnectionFailure(long j);

    public static native ClientResult start(ClientConfig clientConfig);

    public static native void stop();

    public static void touch() {
    }

    public static native void vktDismissPendingCaptcha();

    public static native String vktPendingCaptchaURL();

    public static native byte[] whiteboxEncrypt(byte[] bArr);
}
