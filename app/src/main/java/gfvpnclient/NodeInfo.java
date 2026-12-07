package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class NodeInfo implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public NodeInfo(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof NodeInfo)) {
            return false;
        }
        NodeInfo nodeInfo = (NodeInfo) obj;
        if (getConnectionID() != nodeInfo.getConnectionID()) {
            return false;
        }
        String transportType = getTransportType();
        String transportType2 = nodeInfo.getTransportType();
        if (transportType == null) {
            if (transportType2 != null) {
                return false;
            }
        } else if (!transportType.equals(transportType2)) {
            return false;
        }
        String sni = getSNI();
        String sni2 = nodeInfo.getSNI();
        if (sni == null) {
            if (sni2 != null) {
                return false;
            }
        } else if (!sni.equals(sni2)) {
            return false;
        }
        String host = getHost();
        String host2 = nodeInfo.getHost();
        if (host == null) {
            if (host2 != null) {
                return false;
            }
        } else if (!host.equals(host2)) {
            return false;
        }
        String ip = getIP();
        String ip2 = nodeInfo.getIP();
        if (ip == null) {
            if (ip2 != null) {
                return false;
            }
        } else if (!ip.equals(ip2)) {
            return false;
        }
        String backendGroup = getBackendGroup();
        String backendGroup2 = nodeInfo.getBackendGroup();
        if (backendGroup == null) {
            return backendGroup2 == null;
        }
        return backendGroup.equals(backendGroup2);
    }

    public final native String getBackendGroup();

    public final native long getConnectionID();

    public final native String getHost();

    public final native String getIP();

    public final native String getSNI();

    public final native String getTransportType();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{Long.valueOf(getConnectionID()), getTransportType(), getSNI(), getHost(), getIP(), getBackendGroup()});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setBackendGroup(String str);

    public final native void setConnectionID(long j);

    public final native void setHost(String str);

    public final native void setIP(String str);

    public final native void setSNI(String str);

    public final native void setTransportType(String str);

    public String toString() {
        return "NodeInfo{ConnectionID:" + getConnectionID() + ",TransportType:" + getTransportType() + ",SNI:" + getSNI() + ",Host:" + getHost() + ",IP:" + getIP() + ",BackendGroup:" + getBackendGroup() + ",}";
    }

    public NodeInfo() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
