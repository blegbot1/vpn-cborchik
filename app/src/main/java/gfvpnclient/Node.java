package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class Node implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public Node(String str, String str2, long j, long j7, byte[] bArr, String str3) {
        int i__NewNode = __NewNode(str, str2, j, j7, bArr, str3);
        this.refnum = i__NewNode;
        Seq.trackGoRef(i__NewNode, this);
    }

    private static native int __NewNode(String str, String str2, long j, long j7, byte[] bArr, String str3);

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof Node)) {
            return false;
        }
        Node node = (Node) obj;
        String nodeType = getNodeType();
        String nodeType2 = node.getNodeType();
        if (nodeType == null) {
            if (nodeType2 != null) {
                return false;
            }
        } else if (!nodeType.equals(nodeType2)) {
            return false;
        }
        String backendGroup = getBackendGroup();
        String backendGroup2 = node.getBackendGroup();
        if (backendGroup == null) {
            if (backendGroup2 != null) {
                return false;
            }
        } else if (!backendGroup.equals(backendGroup2)) {
            return false;
        }
        if (getNodePrio() != node.getNodePrio()) {
            return false;
        }
        byte[] config = getConfig();
        byte[] config2 = node.getConfig();
        if (config == null) {
            if (config2 != null) {
                return false;
            }
        } else if (!config.equals(config2)) {
            return false;
        }
        String hash = getHash();
        String hash2 = node.getHash();
        if (hash == null) {
            if (hash2 != null) {
                return false;
            }
        } else if (!hash.equals(hash2)) {
            return false;
        }
        return getLatency() == node.getLatency() && getLocalResolver() == node.getLocalResolver();
    }

    public final native String getBackendGroup();

    public final native byte[] getConfig();

    public final native String getHash();

    public final native long getLatency();

    public final native boolean getLocalResolver();

    public final native long getNodePrio();

    public final native String getNodeType();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getNodeType(), getBackendGroup(), Long.valueOf(getNodePrio()), getConfig(), getHash(), Long.valueOf(getLatency()), Boolean.valueOf(getLocalResolver())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setBackendGroup(String str);

    public final native void setConfig(byte[] bArr);

    public final native void setHash(String str);

    public final native void setLatency(long j);

    public final native void setLocalResolver(boolean z7);

    public final native void setNodePrio(long j);

    public final native void setNodeType(String str);

    public String toString() {
        return "Node{NodeType:" + getNodeType() + ",BackendGroup:" + getBackendGroup() + ",NodePrio:" + getNodePrio() + ",Config:" + getConfig() + ",Hash:" + getHash() + ",Latency:" + getLatency() + ",LocalResolver:" + getLocalResolver() + ",}";
    }

    public Node(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }
}
