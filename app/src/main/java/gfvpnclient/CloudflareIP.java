package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class CloudflareIP implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public CloudflareIP(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof CloudflareIP)) {
            return false;
        }
        String ip = getIP();
        String ip2 = ((CloudflareIP) obj).getIP();
        if (ip == null) {
            return ip2 == null;
        }
        return ip.equals(ip2);
    }

    public final native String getIP();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getIP()});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setIP(String str);

    public String toString() {
        return "CloudflareIP{IP:" + getIP() + ",}";
    }

    public CloudflareIP() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
