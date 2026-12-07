package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class ParameterSpec implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public ParameterSpec(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        return obj != null && (obj instanceof ParameterSpec) && getRequired() == ((ParameterSpec) obj).getRequired();
    }

    public final native boolean getRequired();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{Boolean.valueOf(getRequired())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setRequired(boolean z7);

    public String toString() {
        return "ParameterSpec{Required:" + getRequired() + ",}";
    }

    public ParameterSpec() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
