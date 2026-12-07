package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class ClientResult implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public ClientResult(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof ClientResult)) {
            return false;
        }
        ClientResult clientResult = (ClientResult) obj;
        String configVersion = getConfigVersion();
        String configVersion2 = clientResult.getConfigVersion();
        if (configVersion == null) {
            if (configVersion2 != null) {
                return false;
            }
        } else if (!configVersion.equals(configVersion2)) {
            return false;
        }
        if (getPort() != clientResult.getPort() || getHTTPProxyPort() != clientResult.getHTTPProxyPort()) {
            return false;
        }
        String socksUsername = getSocksUsername();
        String socksUsername2 = clientResult.getSocksUsername();
        if (socksUsername == null) {
            if (socksUsername2 != null) {
                return false;
            }
        } else if (!socksUsername.equals(socksUsername2)) {
            return false;
        }
        String socksPassword = getSocksPassword();
        String socksPassword2 = clientResult.getSocksPassword();
        if (socksPassword == null) {
            if (socksPassword2 != null) {
                return false;
            }
        } else if (!socksPassword.equals(socksPassword2)) {
            return false;
        }
        Exception error = getError();
        Exception error2 = clientResult.getError();
        if (error == null) {
            return error2 == null;
        }
        return error.equals(error2);
    }

    public final native String getConfigVersion();

    public final native Exception getError();

    public final native long getHTTPProxyPort();

    public final native long getPort();

    public final native String getSocksPassword();

    public final native String getSocksUsername();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getConfigVersion(), Long.valueOf(getPort()), Long.valueOf(getHTTPProxyPort()), getSocksUsername(), getSocksPassword(), getError()});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setConfigVersion(String str);

    public final native void setError(Exception exc);

    public final native void setHTTPProxyPort(long j);

    public final native void setPort(long j);

    public final native void setSocksPassword(String str);

    public final native void setSocksUsername(String str);

    public String toString() {
        return "ClientResult{ConfigVersion:" + getConfigVersion() + ",Port:" + getPort() + ",HTTPProxyPort:" + getHTTPProxyPort() + ",SocksUsername:" + getSocksUsername() + ",SocksPassword:" + getSocksPassword() + ",Error:" + getError() + ",}";
    }

    public ClientResult() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
