package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class VPNClientsManager implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public VPNClientsManager(long j) {
        int i__NewVPNClientsManager = __NewVPNClientsManager(j);
        this.refnum = i__NewVPNClientsManager;
        Seq.trackGoRef(i__NewVPNClientsManager, this);
    }

    private static native int __NewVPNClientsManager(long j);

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof VPNClientsManager)) {
            return false;
        }
        return true;
    }

    public int hashCode() {
        return Arrays.hashCode(new Object[0]);
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public native long len();

    public native void shutdown(long j);

    public String toString() {
        return "VPNClientsManager{}";
    }

    public VPNClientsManager(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }
}
