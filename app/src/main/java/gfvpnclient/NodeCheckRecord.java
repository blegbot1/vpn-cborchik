package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class NodeCheckRecord implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public NodeCheckRecord(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof NodeCheckRecord)) {
            return false;
        }
        NodeCheckRecord nodeCheckRecord = (NodeCheckRecord) obj;
        String timestamp = getTimestamp();
        String timestamp2 = nodeCheckRecord.getTimestamp();
        if (timestamp == null) {
            if (timestamp2 != null) {
                return false;
            }
        } else if (!timestamp.equals(timestamp2)) {
            return false;
        }
        String configVersion = getConfigVersion();
        String configVersion2 = nodeCheckRecord.getConfigVersion();
        if (configVersion == null) {
            if (configVersion2 != null) {
                return false;
            }
        } else if (!configVersion.equals(configVersion2)) {
            return false;
        }
        String nodeType = getNodeType();
        String nodeType2 = nodeCheckRecord.getNodeType();
        if (nodeType == null) {
            if (nodeType2 != null) {
                return false;
            }
        } else if (!nodeType.equals(nodeType2)) {
            return false;
        }
        String transportProto = getTransportProto();
        String transportProto2 = nodeCheckRecord.getTransportProto();
        if (transportProto == null) {
            if (transportProto2 != null) {
                return false;
            }
        } else if (!transportProto.equals(transportProto2)) {
            return false;
        }
        String backendGroup = getBackendGroup();
        String backendGroup2 = nodeCheckRecord.getBackendGroup();
        if (backendGroup == null) {
            if (backendGroup2 != null) {
                return false;
            }
        } else if (!backendGroup.equals(backendGroup2)) {
            return false;
        }
        String sni = getSNI();
        String sni2 = nodeCheckRecord.getSNI();
        if (sni == null) {
            if (sni2 != null) {
                return false;
            }
        } else if (!sni.equals(sni2)) {
            return false;
        }
        String host = getHost();
        String host2 = nodeCheckRecord.getHost();
        if (host == null) {
            if (host2 != null) {
                return false;
            }
        } else if (!host.equals(host2)) {
            return false;
        }
        String ip = getIP();
        String ip2 = nodeCheckRecord.getIP();
        if (ip == null) {
            if (ip2 != null) {
                return false;
            }
        } else if (!ip.equals(ip2)) {
            return false;
        }
        String port = getPort();
        String port2 = nodeCheckRecord.getPort();
        if (port == null) {
            if (port2 != null) {
                return false;
            }
        } else if (!port.equals(port2)) {
            return false;
        }
        String rawReserved = getRawReserved();
        String rawReserved2 = nodeCheckRecord.getRawReserved();
        if (rawReserved == null) {
            if (rawReserved2 != null) {
                return false;
            }
        } else if (!rawReserved.equals(rawReserved2)) {
            return false;
        }
        String rawFront = getRawFront();
        String rawFront2 = nodeCheckRecord.getRawFront();
        if (rawFront == null) {
            if (rawFront2 != null) {
                return false;
            }
        } else if (!rawFront.equals(rawFront2)) {
            return false;
        }
        String rawHost = getRawHost();
        String rawHost2 = nodeCheckRecord.getRawHost();
        if (rawHost == null) {
            if (rawHost2 != null) {
                return false;
            }
        } else if (!rawHost.equals(rawHost2)) {
            return false;
        }
        String rawIP = getRawIP();
        String rawIP2 = nodeCheckRecord.getRawIP();
        if (rawIP == null) {
            if (rawIP2 != null) {
                return false;
            }
        } else if (!rawIP.equals(rawIP2)) {
            return false;
        }
        if (getOK() != nodeCheckRecord.getOK() || getSkipped() != nodeCheckRecord.getSkipped()) {
            return false;
        }
        String phase = getPhase();
        String phase2 = nodeCheckRecord.getPhase();
        if (phase == null) {
            if (phase2 != null) {
                return false;
            }
        } else if (!phase.equals(phase2)) {
            return false;
        }
        if (getLatencyMs() != nodeCheckRecord.getLatencyMs() || getFetchMs() != nodeCheckRecord.getFetchMs() || getWireBytes() != nodeCheckRecord.getWireBytes() || getAttempts() != nodeCheckRecord.getAttempts()) {
            return false;
        }
        String error = getError();
        String error2 = nodeCheckRecord.getError();
        if (error == null) {
            if (error2 != null) {
                return false;
            }
        } else if (!error.equals(error2)) {
            return false;
        }
        return getDurationMs() == nodeCheckRecord.getDurationMs();
    }

    public final native long getAttempts();

    public final native String getBackendGroup();

    public final native String getConfigVersion();

    public final native long getDurationMs();

    public final native String getError();

    public final native long getFetchMs();

    public final native String getHost();

    public final native String getIP();

    public final native long getLatencyMs();

    public final native String getNodeType();

    public final native boolean getOK();

    public final native String getPhase();

    public final native String getPort();

    public final native String getRawFront();

    public final native String getRawHost();

    public final native String getRawIP();

    public final native String getRawReserved();

    public final native String getSNI();

    public final native boolean getSkipped();

    public final native String getTimestamp();

    public final native String getTransportProto();

    public final native long getWireBytes();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getTimestamp(), getConfigVersion(), getNodeType(), getTransportProto(), getBackendGroup(), getSNI(), getHost(), getIP(), getPort(), getRawReserved(), getRawFront(), getRawHost(), getRawIP(), Boolean.valueOf(getOK()), Boolean.valueOf(getSkipped()), getPhase(), Long.valueOf(getLatencyMs()), Long.valueOf(getFetchMs()), Long.valueOf(getWireBytes()), Long.valueOf(getAttempts()), getError(), Long.valueOf(getDurationMs())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setAttempts(long j);

    public final native void setBackendGroup(String str);

    public final native void setConfigVersion(String str);

    public final native void setDurationMs(long j);

    public final native void setError(String str);

    public final native void setFetchMs(long j);

    public final native void setHost(String str);

    public final native void setIP(String str);

    public final native void setLatencyMs(long j);

    public final native void setNodeType(String str);

    public final native void setOK(boolean z7);

    public final native void setPhase(String str);

    public final native void setPort(String str);

    public final native void setRawFront(String str);

    public final native void setRawHost(String str);

    public final native void setRawIP(String str);

    public final native void setRawReserved(String str);

    public final native void setSNI(String str);

    public final native void setSkipped(boolean z7);

    public final native void setTimestamp(String str);

    public final native void setTransportProto(String str);

    public final native void setWireBytes(long j);

    public String toString() {
        return "NodeCheckRecord{Timestamp:" + getTimestamp() + ",ConfigVersion:" + getConfigVersion() + ",NodeType:" + getNodeType() + ",TransportProto:" + getTransportProto() + ",BackendGroup:" + getBackendGroup() + ",SNI:" + getSNI() + ",Host:" + getHost() + ",IP:" + getIP() + ",Port:" + getPort() + ",RawReserved:" + getRawReserved() + ",RawFront:" + getRawFront() + ",RawHost:" + getRawHost() + ",RawIP:" + getRawIP() + ",OK:" + getOK() + ",Skipped:" + getSkipped() + ",Phase:" + getPhase() + ",LatencyMs:" + getLatencyMs() + ",FetchMs:" + getFetchMs() + ",WireBytes:" + getWireBytes() + ",Attempts:" + getAttempts() + ",Error:" + getError() + ",DurationMs:" + getDurationMs() + ",}";
    }

    public NodeCheckRecord() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
