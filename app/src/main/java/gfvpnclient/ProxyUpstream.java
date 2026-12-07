package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class ProxyUpstream implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public ProxyUpstream(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public native void close();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof ProxyUpstream)) {
            return false;
        }
        ProxyUpstream proxyUpstream = (ProxyUpstream) obj;
        String address = getAddress();
        String address2 = proxyUpstream.getAddress();
        if (address == null) {
            if (address2 != null) {
                return false;
            }
        } else if (!address.equals(address2)) {
            return false;
        }
        return getHealthy() == proxyUpstream.getHealthy();
    }

    public final native String getAddress();

    public final native boolean getHealthy();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getAddress(), Boolean.valueOf(getHealthy())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setAddress(String str);

    public final native void setHealthy(boolean z7);

    public String toString() {
        return "ProxyUpstream{Address:" + getAddress() + ",Healthy:" + getHealthy() + ",}";
    }

    public ProxyUpstream() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
