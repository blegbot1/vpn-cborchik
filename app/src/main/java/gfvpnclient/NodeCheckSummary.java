package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class NodeCheckSummary implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public NodeCheckSummary(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof NodeCheckSummary)) {
            return false;
        }
        NodeCheckSummary nodeCheckSummary = (NodeCheckSummary) obj;
        String configVersion = getConfigVersion();
        String configVersion2 = nodeCheckSummary.getConfigVersion();
        if (configVersion == null) {
            if (configVersion2 != null) {
                return false;
            }
        } else if (!configVersion.equals(configVersion2)) {
            return false;
        }
        return getTotal() == nodeCheckSummary.getTotal() && getPassed() == nodeCheckSummary.getPassed() && getFailed() == nodeCheckSummary.getFailed() && getSkipped() == nodeCheckSummary.getSkipped() && getDurationMs() == nodeCheckSummary.getDurationMs();
    }

    public native String formatTable();

    public final native String getConfigVersion();

    public final native long getDurationMs();

    public final native long getFailed();

    public final native long getPassed();

    public final native long getSkipped();

    public final native long getTotal();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getConfigVersion(), Long.valueOf(getTotal()), Long.valueOf(getPassed()), Long.valueOf(getFailed()), Long.valueOf(getSkipped()), Long.valueOf(getDurationMs())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setConfigVersion(String str);

    public final native void setDurationMs(long j);

    public final native void setFailed(long j);

    public final native void setPassed(long j);

    public final native void setSkipped(long j);

    public final native void setTotal(long j);

    public String toString() {
        return "NodeCheckSummary{ConfigVersion:" + getConfigVersion() + ",Total:" + getTotal() + ",Passed:" + getPassed() + ",Failed:" + getFailed() + ",Skipped:" + getSkipped() + ",DurationMs:" + getDurationMs() + ",}";
    }

    public NodeCheckSummary() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
