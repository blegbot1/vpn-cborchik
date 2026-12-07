package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class IEPController implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public IEPController(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof IEPController)) {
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

    public native String localAddress(String str);

    public native void stop(String str);

    public native void stopAllTransports();

    public String toString() {
        return "IEPController{}";
    }
}
