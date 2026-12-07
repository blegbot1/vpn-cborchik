package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class SocksCredentials implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public SocksCredentials(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof SocksCredentials)) {
            return false;
        }
        SocksCredentials socksCredentials = (SocksCredentials) obj;
        String username = getUsername();
        String username2 = socksCredentials.getUsername();
        if (username == null) {
            if (username2 != null) {
                return false;
            }
        } else if (!username.equals(username2)) {
            return false;
        }
        String password = getPassword();
        String password2 = socksCredentials.getPassword();
        if (password == null) {
            return password2 == null;
        }
        return password.equals(password2);
    }

    public final native String getPassword();

    public final native String getUsername();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getUsername(), getPassword()});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setPassword(String str);

    public final native void setUsername(String str);

    public String toString() {
        return "SocksCredentials{Username:" + getUsername() + ",Password:" + getPassword() + ",}";
    }

    public SocksCredentials() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
