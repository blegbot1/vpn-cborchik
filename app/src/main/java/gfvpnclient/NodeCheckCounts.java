package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class NodeCheckCounts implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public NodeCheckCounts(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof NodeCheckCounts)) {
            return false;
        }
        NodeCheckCounts nodeCheckCounts = (NodeCheckCounts) obj;
        return getTotal() == nodeCheckCounts.getTotal() && getPassed() == nodeCheckCounts.getPassed() && getFailed() == nodeCheckCounts.getFailed() && getSkipped() == nodeCheckCounts.getSkipped();
    }

    public final native long getFailed();

    public final native long getPassed();

    public final native long getSkipped();

    public final native long getTotal();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{Long.valueOf(getTotal()), Long.valueOf(getPassed()), Long.valueOf(getFailed()), Long.valueOf(getSkipped())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setFailed(long j);

    public final native void setPassed(long j);

    public final native void setSkipped(long j);

    public final native void setTotal(long j);

    public String toString() {
        return "NodeCheckCounts{Total:" + getTotal() + ",Passed:" + getPassed() + ",Failed:" + getFailed() + ",Skipped:" + getSkipped() + ",}";
    }

    public NodeCheckCounts() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
