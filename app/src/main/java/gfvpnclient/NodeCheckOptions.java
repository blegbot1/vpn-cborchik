package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class NodeCheckOptions implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public NodeCheckOptions(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof NodeCheckOptions)) {
            return false;
        }
        NodeCheckOptions nodeCheckOptions = (NodeCheckOptions) obj;
        String workDir = getWorkDir();
        String workDir2 = nodeCheckOptions.getWorkDir();
        if (workDir == null) {
            if (workDir2 != null) {
                return false;
            }
        } else if (!workDir.equals(workDir2)) {
            return false;
        }
        String configSource = getConfigSource();
        String configSource2 = nodeCheckOptions.getConfigSource();
        if (configSource == null) {
            if (configSource2 != null) {
                return false;
            }
        } else if (!configSource.equals(configSource2)) {
            return false;
        }
        String countryCode = getCountryCode();
        String countryCode2 = nodeCheckOptions.getCountryCode();
        if (countryCode == null) {
            if (countryCode2 != null) {
                return false;
            }
        } else if (!countryCode.equals(countryCode2)) {
            return false;
        }
        if (getWorkers() != nodeCheckOptions.getWorkers() || getLimit() != nodeCheckOptions.getLimit() || getShuffle() != nodeCheckOptions.getShuffle() || getRetries() != nodeCheckOptions.getRetries() || getTimeoutSeconds() != nodeCheckOptions.getTimeoutSeconds() || getJitterMaxMs() != nodeCheckOptions.getJitterMaxMs()) {
            return false;
        }
        String outPath = getOutPath();
        String outPath2 = nodeCheckOptions.getOutPath();
        if (outPath == null) {
            if (outPath2 != null) {
                return false;
            }
        } else if (!outPath.equals(outPath2)) {
            return false;
        }
        return getVerbose() == nodeCheckOptions.getVerbose() && getListOnly() == nodeCheckOptions.getListOnly();
    }

    public final native String getConfigSource();

    public final native String getCountryCode();

    public final native long getJitterMaxMs();

    public final native long getLimit();

    public final native boolean getListOnly();

    public final native String getOutPath();

    public final native long getRetries();

    public final native boolean getShuffle();

    public final native long getTimeoutSeconds();

    public final native boolean getVerbose();

    public final native String getWorkDir();

    public final native long getWorkers();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getWorkDir(), getConfigSource(), getCountryCode(), Long.valueOf(getWorkers()), Long.valueOf(getLimit()), Boolean.valueOf(getShuffle()), Long.valueOf(getRetries()), Long.valueOf(getTimeoutSeconds()), Long.valueOf(getJitterMaxMs()), getOutPath(), Boolean.valueOf(getVerbose()), Boolean.valueOf(getListOnly())});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setConfigSource(String str);

    public final native void setCountryCode(String str);

    public final native void setJitterMaxMs(long j);

    public final native void setLimit(long j);

    public final native void setListOnly(boolean z7);

    public final native void setOutPath(String str);

    public final native void setRetries(long j);

    public final native void setShuffle(boolean z7);

    public final native void setTimeoutSeconds(long j);

    public final native void setVerbose(boolean z7);

    public final native void setWorkDir(String str);

    public final native void setWorkers(long j);

    public String toString() {
        return "NodeCheckOptions{WorkDir:" + getWorkDir() + ",ConfigSource:" + getConfigSource() + ",CountryCode:" + getCountryCode() + ",Workers:" + getWorkers() + ",Limit:" + getLimit() + ",Shuffle:" + getShuffle() + ",Retries:" + getRetries() + ",TimeoutSeconds:" + getTimeoutSeconds() + ",JitterMaxMs:" + getJitterMaxMs() + ",OutPath:" + getOutPath() + ",Verbose:" + getVerbose() + ",ListOnly:" + getListOnly() + ",}";
    }

    public NodeCheckOptions() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
