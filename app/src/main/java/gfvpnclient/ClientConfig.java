package gfvpnclient;

import go.Seq;
import java.util.Arrays;

/* JADX INFO: loaded from: C:\Users\citha\AppData\Local\Temp\opencode\bs\classes.dex */
public final class ClientConfig implements Seq.Proxy {
    private final int refnum;

    static {
        Gfvpnclient.touch();
    }

    public ClientConfig(int i) {
        this.refnum = i;
        Seq.trackGoRef(i, this);
    }

    private static native int __New();

    public boolean equals(Object obj) {
        if (obj == null || !(obj instanceof ClientConfig)) {
            return false;
        }
        ClientConfig clientConfig = (ClientConfig) obj;
        String workDir = getWorkDir();
        String workDir2 = clientConfig.getWorkDir();
        if (workDir == null) {
            if (workDir2 != null) {
                return false;
            }
        } else if (!workDir.equals(workDir2)) {
            return false;
        }
        String logFile = getLogFile();
        String logFile2 = clientConfig.getLogFile();
        if (logFile == null) {
            if (logFile2 != null) {
                return false;
            }
        } else if (!logFile.equals(logFile2)) {
            return false;
        }
        if (getListeningPort() != clientConfig.getListeningPort() || getMaxRetries() != clientConfig.getMaxRetries() || getSimultaneousConnections() != clientConfig.getSimultaneousConnections()) {
            return false;
        }
        String localeCountryCode = getLocaleCountryCode();
        String localeCountryCode2 = clientConfig.getLocaleCountryCode();
        if (localeCountryCode == null) {
            if (localeCountryCode2 != null) {
                return false;
            }
        } else if (!localeCountryCode.equals(localeCountryCode2)) {
            return false;
        }
        String forceConfigCountry = getForceConfigCountry();
        String forceConfigCountry2 = clientConfig.getForceConfigCountry();
        if (forceConfigCountry == null) {
            if (forceConfigCountry2 != null) {
                return false;
            }
        } else if (!forceConfigCountry.equals(forceConfigCountry2)) {
            return false;
        }
        String clientIdentifier = getClientIdentifier();
        String clientIdentifier2 = clientConfig.getClientIdentifier();
        if (clientIdentifier == null) {
            if (clientIdentifier2 != null) {
                return false;
            }
        } else if (!clientIdentifier.equals(clientIdentifier2)) {
            return false;
        }
        String serverSelection = getServerSelection();
        String serverSelection2 = clientConfig.getServerSelection();
        if (serverSelection == null) {
            if (serverSelection2 != null) {
                return false;
            }
        } else if (!serverSelection.equals(serverSelection2)) {
            return false;
        }
        String transport = getTransport();
        String transport2 = clientConfig.getTransport();
        if (transport == null) {
            if (transport2 != null) {
                return false;
            }
        } else if (!transport.equals(transport2)) {
            return false;
        }
        String nodeRotationEnabled = getNodeRotationEnabled();
        String nodeRotationEnabled2 = clientConfig.getNodeRotationEnabled();
        if (nodeRotationEnabled == null) {
            if (nodeRotationEnabled2 != null) {
                return false;
            }
        } else if (!nodeRotationEnabled.equals(nodeRotationEnabled2)) {
            return false;
        }
        if (getMaxConcurrentAttempts() != clientConfig.getMaxConcurrentAttempts()) {
            return false;
        }
        String useRemoteConfig = getUseRemoteConfig();
        String useRemoteConfig2 = clientConfig.getUseRemoteConfig();
        if (useRemoteConfig == null) {
            if (useRemoteConfig2 != null) {
                return false;
            }
        } else if (!useRemoteConfig.equals(useRemoteConfig2)) {
            return false;
        }
        String useCachedNodes = getUseCachedNodes();
        String useCachedNodes2 = clientConfig.getUseCachedNodes();
        if (useCachedNodes == null) {
            if (useCachedNodes2 != null) {
                return false;
            }
        } else if (!useCachedNodes.equals(useCachedNodes2)) {
            return false;
        }
        String splitTunnelEnabled = getSplitTunnelEnabled();
        String splitTunnelEnabled2 = clientConfig.getSplitTunnelEnabled();
        if (splitTunnelEnabled == null) {
            if (splitTunnelEnabled2 != null) {
                return false;
            }
        } else if (!splitTunnelEnabled.equals(splitTunnelEnabled2)) {
            return false;
        }
        String socksAuthEnabled = getSocksAuthEnabled();
        String socksAuthEnabled2 = clientConfig.getSocksAuthEnabled();
        if (socksAuthEnabled == null) {
            return socksAuthEnabled2 == null;
        }
        return socksAuthEnabled.equals(socksAuthEnabled2);
    }

    public final native String getClientIdentifier();

    public final native String getForceConfigCountry();

    public final native long getListeningPort();

    public final native String getLocaleCountryCode();

    public final native String getLogFile();

    public final native long getMaxConcurrentAttempts();

    public final native long getMaxRetries();

    public final native String getNodeRotationEnabled();

    public final native String getServerSelection();

    public final native long getSimultaneousConnections();

    public final native String getSocksAuthEnabled();

    public final native String getSplitTunnelEnabled();

    public final native String getTransport();

    public final native String getUseCachedNodes();

    public final native String getUseRemoteConfig();

    public final native String getWorkDir();

    public int hashCode() {
        return Arrays.hashCode(new Object[]{getWorkDir(), getLogFile(), Long.valueOf(getListeningPort()), Long.valueOf(getMaxRetries()), Long.valueOf(getSimultaneousConnections()), getLocaleCountryCode(), getForceConfigCountry(), getClientIdentifier(), getServerSelection(), getTransport(), getNodeRotationEnabled(), Long.valueOf(getMaxConcurrentAttempts()), getUseRemoteConfig(), getUseCachedNodes(), getSplitTunnelEnabled(), getSocksAuthEnabled()});
    }

    @Override // go.Seq.GoObject
    public final int incRefnum() {
        Seq.incGoRef(this.refnum, this);
        return this.refnum;
    }

    public final native void setClientIdentifier(String str);

    public final native void setForceConfigCountry(String str);

    public final native void setListeningPort(long j);

    public final native void setLocaleCountryCode(String str);

    public final native void setLogFile(String str);

    public final native void setMaxConcurrentAttempts(long j);

    public final native void setMaxRetries(long j);

    public final native void setNodeRotationEnabled(String str);

    public final native void setServerSelection(String str);

    public final native void setSimultaneousConnections(long j);

    public final native void setSocksAuthEnabled(String str);

    public final native void setSplitTunnelEnabled(String str);

    public final native void setTransport(String str);

    public final native void setUseCachedNodes(String str);

    public final native void setUseRemoteConfig(String str);

    public final native void setWorkDir(String str);

    public String toString() {
        return "ClientConfig{WorkDir:" + getWorkDir() + ",LogFile:" + getLogFile() + ",ListeningPort:" + getListeningPort() + ",MaxRetries:" + getMaxRetries() + ",SimultaneousConnections:" + getSimultaneousConnections() + ",LocaleCountryCode:" + getLocaleCountryCode() + ",ForceConfigCountry:" + getForceConfigCountry() + ",ClientIdentifier:" + getClientIdentifier() + ",ServerSelection:" + getServerSelection() + ",Transport:" + getTransport() + ",NodeRotationEnabled:" + getNodeRotationEnabled() + ",MaxConcurrentAttempts:" + getMaxConcurrentAttempts() + ",UseRemoteConfig:" + getUseRemoteConfig() + ",UseCachedNodes:" + getUseCachedNodes() + ",SplitTunnelEnabled:" + getSplitTunnelEnabled() + ",SocksAuthEnabled:" + getSocksAuthEnabled() + ",}";
    }

    public ClientConfig() {
        int i__New = __New();
        this.refnum = i__New;
        Seq.trackGoRef(i__New, this);
    }
}
