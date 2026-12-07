package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class LoadBalancer implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public LoadBalancer(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof LoadBalancer)) {
            return false;
        }
        return true;
    }

    public native long getHTTPProxyPort();

    public native long getPort();

    public native String getServerAddr();

    public int hashCode() {
        return Arrays.hashCode(new Object[0]);
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public native void markUpstreamUnhealthy(long j);

    public native void resetUpstream(long j);

    public native void setGlobalBandwidthLimit(double d4, double d7, long j);

    public native void setGlobalBandwidthLimitMbps(double d4, double d7);

    public native void stop();

    public String toString() {
        return "LoadBalancer{}";
    }
}
