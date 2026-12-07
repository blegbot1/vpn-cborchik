package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class NodeDistributionGroup implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public NodeDistributionGroup(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof NodeDistributionGroup)) {
            return false;
        }
        NodeDistributionGroup nodeDistributionGroup = (NodeDistributionGroup) obj;
        if (getGroupID() != nodeDistributionGroup.getGroupID()) {
            return false;
        }
        String transportTag = getTransportTag();
        String transportTag2 = nodeDistributionGroup.getTransportTag();
        if (transportTag == null) {
            if (transportTag2 != null) {
                return false;
            }
        } else if (!transportTag.equals(transportTag2)) {
            return false;
        }
        String backendGroup = getBackendGroup();
        String backendGroup2 = nodeDistributionGroup.getBackendGroup();
        if (backendGroup == null) {
            return backendGroup2 == null;
        }
        return backendGroup.equals(backendGroup2);
    }

    public final native String getBackendGroup();

    public final native long getGroupID();

    public final native String getTransportTag();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{Long.valueOf(getGroupID()), getTransportTag(), getBackendGroup()});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setBackendGroup(String str);

    public final native void setGroupID(long j);

    public final native void setTransportTag(String str);

    public String toString() {
        return "NodeDistributionGroup{GroupID:" + getGroupID() + ",TransportTag:" + getTransportTag() + ",BackendGroup:" + getBackendGroup() + ",}";
    }

    public NodeDistributionGroup() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
