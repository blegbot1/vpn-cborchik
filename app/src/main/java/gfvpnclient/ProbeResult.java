package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class ProbeResult implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public ProbeResult(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof ProbeResult)) {
            return false;
        }
        ProbeResult probeResult = (ProbeResult) obj;
        AttemptResult attemptResult = getAttemptResult();
        AttemptResult attemptResult2 = probeResult.getAttemptResult();
        if (attemptResult == null) {
            if (attemptResult2 != null) {
                return false;
            }
        } else if (!attemptResult.equals(attemptResult2)) {
            return false;
        }
        if (getProbeSlotID() != probeResult.getProbeSlotID()) {
            return false;
        }
        String useNodeType = getUseNodeType();
        String useNodeType2 = probeResult.getUseNodeType();
        if (useNodeType == null) {
            if (useNodeType2 != null) {
                return false;
            }
        } else if (!useNodeType.equals(useNodeType2)) {
            return false;
        }
        if (getAttemptNum() != probeResult.getAttemptNum()) {
            return false;
        }
        Exception error = getError();
        Exception error2 = probeResult.getError();
        if (error == null) {
            return error2 == null;
        }
        return error.equals(error2);
    }

    public final native long getAttemptNum();

    public final native AttemptResult getAttemptResult();

    public final native Exception getError();

    public final native long getProbeSlotID();

    public final native String getUseNodeType();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getAttemptResult(), Long.valueOf(getProbeSlotID()), getUseNodeType(), Long.valueOf(getAttemptNum()), getError()});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setAttemptNum(long j);

    public final native void setAttemptResult(AttemptResult attemptResult);

    public final native void setError(Exception exc);

    public final native void setProbeSlotID(long j);

    public final native void setUseNodeType(String str);

    public String toString() {
        return "ProbeResult{AttemptResult:" + getAttemptResult() + ",ProbeSlotID:" + getProbeSlotID() + ",UseNodeType:" + getUseNodeType() + ",AttemptNum:" + getAttemptNum() + ",Error:" + getError() + ",}";
    }

    public ProbeResult() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
