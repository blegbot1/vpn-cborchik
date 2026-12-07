package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class WhitelistDetectionResult implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public WhitelistDetectionResult(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof WhitelistDetectionResult)) {
            return false;
        }
        WhitelistDetectionResult whitelistDetectionResult = (WhitelistDetectionResult) obj;
        return getDetected() == whitelistDetectionResult.getDetected() && getCanaryReachable() == whitelistDetectionResult.getCanaryReachable() && getCanaryTotal() == whitelistDetectionResult.getCanaryTotal() && getControlReachable() == whitelistDetectionResult.getControlReachable() && getControlTotal() == whitelistDetectionResult.getControlTotal() && getDurationMs() == whitelistDetectionResult.getDurationMs();
    }

    public final native long getCanaryReachable();

    public final native long getCanaryTotal();

    public final native long getControlReachable();

    public final native long getControlTotal();

    public final native boolean getDetected();

    public final native long getDurationMs();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{Boolean.valueOf(getDetected()), Long.valueOf(getCanaryReachable()), Long.valueOf(getCanaryTotal()), Long.valueOf(getControlReachable()), Long.valueOf(getControlTotal()), Long.valueOf(getDurationMs())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setCanaryReachable(long j);

    public final native void setCanaryTotal(long j);

    public final native void setControlReachable(long j);

    public final native void setControlTotal(long j);

    public final native void setDetected(boolean z7);

    public final native void setDurationMs(long j);

    public String toString() {
        return "WhitelistDetectionResult{Detected:" + getDetected() + ",CanaryReachable:" + getCanaryReachable() + ",CanaryTotal:" + getCanaryTotal() + ",ControlReachable:" + getControlReachable() + ",ControlTotal:" + getControlTotal() + ",DurationMs:" + getDurationMs() + ",}";
    }

    public WhitelistDetectionResult() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
