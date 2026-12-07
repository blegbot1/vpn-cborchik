package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class IEPControllersManager implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public IEPControllersManager(long j) {
        int i__NewIEPControllersManager = __NewIEPControllersManager(j);
        this.refnum = i__NewIEPControllersManager;
        Seq.trackGoRef(i__NewIEPControllersManager, this);
    }

    private static native int __NewIEPControllersManager(long j);

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof IEPControllersManager)) {
            return false;
        }
        return true;
    }

    public native IEPController get(long j);

    public int hashCode() {
        return Arrays.hashCode(new Object[0]);
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public native long len();

    public native void set(long j, IEPController iEPController);

    public String toString() {
        return "IEPControllersManager{}";
    }

    public IEPControllersManager(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }
}
