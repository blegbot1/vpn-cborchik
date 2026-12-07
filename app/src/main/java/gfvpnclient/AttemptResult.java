package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class AttemptResult implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public AttemptResult(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof AttemptResult)) {
            return false;
        }
        AttemptResult attemptResult = (AttemptResult) obj;
        if (getIndex() != attemptResult.getIndex()) {
            return false;
        }
        String transportType = getTransportType();
        String transportType2 = attemptResult.getTransportType();
        if (transportType == null) {
            if (transportType2 != null) {
                return false;
            }
        } else if (!transportType.equals(transportType2)) {
            return false;
        }
        String transportProto = getTransportProto();
        String transportProto2 = attemptResult.getTransportProto();
        if (transportProto == null) {
            if (transportProto2 != null) {
                return false;
            }
        } else if (!transportProto.equals(transportProto2)) {
            return false;
        }
        String sni = getSNI();
        String sni2 = attemptResult.getSNI();
        if (sni == null) {
            if (sni2 != null) {
                return false;
            }
        } else if (!sni.equals(sni2)) {
            return false;
        }
        String host = getHost();
        String host2 = attemptResult.getHost();
        if (host == null) {
            if (host2 != null) {
                return false;
            }
        } else if (!host.equals(host2)) {
            return false;
        }
        String ip = getIP();
        String ip2 = attemptResult.getIP();
        if (ip == null) {
            if (ip2 != null) {
                return false;
            }
        } else if (!ip.equals(ip2)) {
            return false;
        }
        String port = getPort();
        String port2 = attemptResult.getPort();
        if (port == null) {
            if (port2 != null) {
                return false;
            }
        } else if (!port.equals(port2)) {
            return false;
        }
        String backendGroup = getBackendGroup();
        String backendGroup2 = attemptResult.getBackendGroup();
        if (backendGroup == null) {
            if (backendGroup2 != null) {
                return false;
            }
        } else if (!backendGroup.equals(backendGroup2)) {
            return false;
        }
        Exception error = getError();
        Exception error2 = attemptResult.getError();
        if (error == null) {
            if (error2 != null) {
                return false;
            }
        } else if (!error.equals(error2)) {
            return false;
        }
        return getHasCFResolver() == attemptResult.getHasCFResolver();
    }

    public final native String getBackendGroup();

    public final native Exception getError();

    public final native boolean getHasCFResolver();

    public final native String getHost();

    public final native String getIP();

    public final native long getIndex();

    public final native String getPort();

    public final native String getSNI();

    public final native String getTransportProto();

    public final native String getTransportType();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{Long.valueOf(getIndex()), getTransportType(), getTransportProto(), getSNI(), getHost(), getIP(), getPort(), getBackendGroup(), getError(), Boolean.valueOf(getHasCFResolver())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setBackendGroup(String str);

    public final native void setError(Exception exc);

    public final native void setHasCFResolver(boolean z7);

    public final native void setHost(String str);

    public final native void setIP(String str);

    public final native void setIndex(long j);

    public final native void setPort(String str);

    public final native void setSNI(String str);

    public final native void setTransportProto(String str);

    public final native void setTransportType(String str);

    public String toString() {
        return "AttemptResult{Index:" + getIndex() + ",TransportType:" + getTransportType() + ",TransportProto:" + getTransportProto() + ",SNI:" + getSNI() + ",Host:" + getHost() + ",IP:" + getIP() + ",Port:" + getPort() + ",BackendGroup:" + getBackendGroup() + ",Error:" + getError() + ",HasCFResolver:" + getHasCFResolver() + ",}";
    }

    public AttemptResult() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
