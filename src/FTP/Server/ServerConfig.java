package FTP.Server;

import FTP.Util.AppPaths;
import FTP.Util.SecurityUtil;
import FTP.Util.Util;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.prefs.Preferences;

/**
 * 管理 FTP 服务端配置，通过 Java Preferences 持久化，全部由 GUI 配置，不依赖外部配置文件。
 */
public class ServerConfig {
    // 同一站点各会话共用，只锁定文件变更的最后一步，不锁定网络传输和复制过程。
    final Object fileChanges = new Object();

    public static final String TLS_BOTH = "TLSv1.2,TLSv1.3";
    public static final String TLS_13 = "TLSv1.3";
    public static final String TLS_12 = "TLSv1.2";

    private static final String PREF_INITIALIZED = "server.initialized";

    private String bindAddress;
    private int controlPort;
    private String rootDirectory;
    private String usersFile;
    private String usersDatabase;
    private int maxConnections;
    private int maxConnectionsPerIp;
    private long sessionTimeout;
    private int authTimeoutSeconds;
    private boolean verboseLogging;
    private int passivePortMin;
    private int passivePortMax;
    private String passivePublicIp;

    private boolean authThrottleEnabled;
    private int authMaxAttempts;
    private int authLockoutMinutes;
    private boolean passiveIpCheck;
    private boolean activeModeAllowed;
    private boolean symlinkDeny;
    private boolean passwordPolicyEnabled;
    private int maxUploadMb;
    private int maxTransferKbps;
    public static final String IP_FILTER_NONE = "none";
    public static final String IP_FILTER_ALLOW = "allow";
    public static final String IP_FILTER_BLOCK = "block";

    private String ipFilterMode;
    private String ipAllowlist;
    private String ipBlocklist;

    private boolean tlsEnabled;
    private String tlsKeystorePath;
    private String tlsKeystorePassword;
    private String tlsProtocols;
    private boolean tlsRequired;
    private boolean tlsDataRequired;
    private SSLContext sslContext;

    private long logMaxSizeBytes;
    private int logMaxBackupFiles;

    public ServerConfig() {
        this.bindAddress = "127.0.0.1";
        this.controlPort = 2121;
        this.rootDirectory = AppPaths.defaultRootDirectory();
        this.usersFile = AppPaths.defaultUsersFile();
        this.usersDatabase = AppPaths.defaultUsersDatabase();
        this.maxConnections = 50;
        this.maxConnectionsPerIp = 5;
        this.sessionTimeout = 300000;
        this.authTimeoutSeconds = 30;
        this.verboseLogging = false;
        this.passivePortMin = 51000;
        this.passivePortMax = 51020;
        this.passivePublicIp = "";

        this.authThrottleEnabled = true;
        this.authMaxAttempts = 5;
        this.authLockoutMinutes = 5;
        this.passiveIpCheck = true;
        this.activeModeAllowed = false;
        this.symlinkDeny = true;
        this.passwordPolicyEnabled = true;
        this.maxUploadMb = 100;
        this.maxTransferKbps = 0;
        this.ipFilterMode = IP_FILTER_NONE;
        this.ipAllowlist = "";
        this.ipBlocklist = "";

        this.tlsEnabled = false;
        this.tlsKeystorePath = "";
        this.tlsKeystorePassword = "";
        this.tlsProtocols = TLS_BOTH;
        this.tlsRequired = false;
        this.tlsDataRequired = true;
        this.logMaxSizeBytes = 5 * 1024 * 1024;
        this.logMaxBackupFiles = 3;
    }

    private static Preferences prefs() {
        return Preferences.userNodeForPackage(ServerConfig.class);
    }

    public static boolean isInitialized() {
        return prefs().getBoolean(PREF_INITIALIZED, false);
    }

    public static void markInitialized() {
        Preferences p = prefs();
        p.putBoolean(PREF_INITIALIZED, true);
        try {
            p.flush();
        } catch (Exception ignored) {}
    }

    /** 枚举本机可选监听地址：默认 127.0.0.1、0.0.0.0 及活动网卡的 IPv4 地址。 */
    public static String[] listLocalIpv4Addresses() {
        Set<String> list = new LinkedHashSet<>();
        list.add("127.0.0.1");
        list.add("0.0.0.0");
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        list.add(addr.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {}
        return list.toArray(new String[0]);
    }

    public void loadFromPreferences() throws IOException {
        Preferences p = prefs();
        bindAddress = p.get("ftp.bind.address", "127.0.0.1").trim();
        if (bindAddress.isEmpty()) bindAddress = "127.0.0.1";
        controlPort = p.getInt("ftp.control.port", 2121);
        rootDirectory = AppPaths.resolveDefault(
                p.get("ftp.root.directory", AppPaths.defaultRootDirectory()),
                AppPaths.REL_ROOT_DIR, AppPaths.defaultRootDirectory());
        usersFile = AppPaths.resolveDefault(
                p.get("ftp.users.file", AppPaths.defaultUsersFile()),
                AppPaths.REL_USERS_FILE, AppPaths.defaultUsersFile());
        String storedDb = p.get("ftp.users.database", AppPaths.defaultUsersDatabase()).trim();
        usersDatabase = storedDb.isEmpty() ? "" : AppPaths.resolveDefault(
                storedDb, AppPaths.REL_USERS_DB, AppPaths.defaultUsersDatabase());
        maxConnections = p.getInt("ftp.max.connections", 50);
        maxConnectionsPerIp = p.getInt("ftp.max.connections.per.ip", 5);
        sessionTimeout = p.getLong("ftp.session.timeout", 300000L);
        authTimeoutSeconds = p.getInt("ftp.auth.timeout.seconds", 30);
        verboseLogging = p.getBoolean("ftp.verbose.logging", false);
        passivePortMin = p.getInt("ftp.passive.port.min", 51000);
        passivePortMax = p.getInt("ftp.passive.port.max", 51020);
        passivePublicIp = p.get("ftp.passive.public.ip", "").trim();

        authThrottleEnabled = p.getBoolean("ftp.auth.throttle.enabled", true);
        authMaxAttempts = p.getInt("ftp.auth.max.attempts", 5);
        authLockoutMinutes = p.getInt("ftp.auth.lockout.minutes", 5);
        passiveIpCheck = p.getBoolean("ftp.passive.ip.check", true);
        activeModeAllowed = p.getBoolean("ftp.active.mode.allowed", false);
        symlinkDeny = p.getBoolean("ftp.symlink.deny", true);
        passwordPolicyEnabled = p.getBoolean("ftp.password.policy.enabled", true);
        maxUploadMb = Math.max(0, p.getInt("ftp.max.upload.mb", 100));
        maxTransferKbps = Math.max(0, p.getInt("ftp.max.transfer.kbps", 0));
        ipAllowlist = p.get("ftp.ip.allowlist", "").trim();
        ipBlocklist = p.get("ftp.ip.blocklist", "").trim();
        String storedMode = p.get("ftp.ip.filter.mode", "").trim();
        if (storedMode.isEmpty()) {
            boolean legacyEnabled = p.getBoolean("ftp.ip.filter.enabled", false);
            if (legacyEnabled && hasIpEntry(ipBlocklist)) ipFilterMode = IP_FILTER_BLOCK;
            else if (legacyEnabled && hasIpEntry(ipAllowlist)) ipFilterMode = IP_FILTER_ALLOW;
            else ipFilterMode = IP_FILTER_NONE;
        } else {
            ipFilterMode = normalizeIpFilterMode(storedMode);
        }

        tlsEnabled = p.getBoolean("ftp.tls.enabled", false);
        tlsKeystorePath = p.get("ftp.tls.keystore.path", "").trim();
        tlsKeystorePassword = p.get("ftp.tls.keystore.password", "");
        tlsProtocols = normalizeTlsProtocols(p.get("ftp.tls.protocols", TLS_BOTH));
        tlsRequired = p.getBoolean("ftp.tls.required", false);
        tlsDataRequired = p.getBoolean("ftp.tls.data.required", true);
        sslContext = null;

        logMaxSizeBytes = p.getLong("ftp.log.max.size.bytes", 5 * 1024 * 1024L);
        logMaxBackupFiles = p.getInt("ftp.log.max.backups", 3);

        validateAndLoadTls();
    }

    static String normalizeIpFilterMode(String raw) {
        if (IP_FILTER_ALLOW.equalsIgnoreCase(raw == null ? "" : raw.trim())) return IP_FILTER_ALLOW;
        if (IP_FILTER_BLOCK.equalsIgnoreCase(raw == null ? "" : raw.trim())) return IP_FILTER_BLOCK;
        return IP_FILTER_NONE;
    }

    private static boolean hasIpEntry(String raw) {
        if (raw == null) return false;
        for (String part : raw.split("[,，\\r\\n]+")) {
            if (!part.trim().isEmpty()) return true;
        }
        return false;
    }

    synchronized boolean allows(String address) {
        if (IP_FILTER_ALLOW.equals(ipFilterMode)) {
            return SecurityUtil.isIpAllowed(address, ipAllowlist, "");
        }
        if (IP_FILTER_BLOCK.equals(ipFilterMode)) {
            return SecurityUtil.isIpAllowed(address, "", ipBlocklist);
        }
        return true;
    }

    // 站点运行时只更新 IP 规则，不重新加载 TLS 或覆盖其他设置。
    synchronized void saveIpRules(String mode, String allow, String block) throws IOException {
        String normalizedMode = normalizeIpFilterMode(mode);
        validateIpRules(normalizedMode, allow, block);
        Preferences p = prefs();
        writeIpRules(p, normalizedMode, allow, block);
        try {
            p.flush();
        } catch (java.util.prefs.BackingStoreException ex) {
            throw new IOException("保存 IP 名单失败，" + Util.describe(ex), ex);
        }
        ipAllowlist = allow;
        ipBlocklist = block;
        ipFilterMode = normalizedMode;
    }

    private static void writeIpRules(Preferences p, String mode, String allow, String block) {
        String normalizedMode = normalizeIpFilterMode(mode);
        p.put("ftp.ip.filter.mode", normalizedMode);
        p.putBoolean("ftp.ip.filter.enabled", !IP_FILTER_NONE.equals(normalizedMode));
        p.put("ftp.ip.allowlist", allow);
        p.put("ftp.ip.blocklist", block);
    }

    static void validateIpRules(String mode, String allow, String block) throws IOException {
        String normalizedMode = normalizeIpFilterMode(mode);
        if (allow.length() > Preferences.MAX_VALUE_LENGTH || block.length() > Preferences.MAX_VALUE_LENGTH)
            throw new IOException("IP 名单过长，请缩短后再保存。");
        if (IP_FILTER_ALLOW.equals(normalizedMode)) {
            if (!hasIpEntry(allow)) throw new IOException("启用白名单时，请至少填写一个 IP 或网段。");
            String err = SecurityUtil.validateIpList(allow);
            if (err != null) throw new IOException("IP 白名单配置错误，" + err);
        } else if (IP_FILTER_BLOCK.equals(normalizedMode)) {
            if (!hasIpEntry(block)) throw new IOException("启用黑名单时，请至少填写一个 IP 或网段。");
            String err = SecurityUtil.validateIpList(block);
            if (err != null) throw new IOException("IP 黑名单配置错误，" + err);
        } else {
            String err = SecurityUtil.validateIpList(allow);
            if (err != null) throw new IOException("IP 白名单配置错误，" + err);
            err = SecurityUtil.validateIpList(block);
            if (err != null) throw new IOException("IP 黑名单配置错误，" + err);
        }
    }

    public void saveToPreferences() throws IOException {
        validateAndLoadTls();
        Preferences p = prefs();
        p.put("ftp.bind.address", bindAddress);
        p.putInt("ftp.control.port", controlPort);
        p.put("ftp.root.directory", rootDirectory);
        p.put("ftp.users.file", usersFile);
        p.put("ftp.users.database", usersDatabase);
        p.putInt("ftp.max.connections", maxConnections);
        p.putInt("ftp.max.connections.per.ip", maxConnectionsPerIp);
        p.putLong("ftp.session.timeout", sessionTimeout);
        p.putInt("ftp.auth.timeout.seconds", authTimeoutSeconds);
        p.putBoolean("ftp.verbose.logging", verboseLogging);
        p.putInt("ftp.passive.port.min", passivePortMin);
        p.putInt("ftp.passive.port.max", passivePortMax);
        p.put("ftp.passive.public.ip", passivePublicIp);

        p.putBoolean("ftp.auth.throttle.enabled", authThrottleEnabled);
        p.putInt("ftp.auth.max.attempts", authMaxAttempts);
        p.putInt("ftp.auth.lockout.minutes", authLockoutMinutes);
        p.putBoolean("ftp.passive.ip.check", passiveIpCheck);
        p.putBoolean("ftp.active.mode.allowed", activeModeAllowed);
        p.putBoolean("ftp.symlink.deny", symlinkDeny);
        p.putBoolean("ftp.password.policy.enabled", passwordPolicyEnabled);
        p.putInt("ftp.max.upload.mb", maxUploadMb);
        p.putInt("ftp.max.transfer.kbps", maxTransferKbps);
        writeIpRules(p, ipFilterMode, ipAllowlist, ipBlocklist);

        p.putBoolean("ftp.tls.enabled", tlsEnabled);
        p.put("ftp.tls.keystore.path", tlsKeystorePath);
        p.put("ftp.tls.keystore.password", tlsKeystorePassword == null ? "" : tlsKeystorePassword);
        p.put("ftp.tls.protocols", normalizeTlsProtocols(tlsProtocols));
        p.putBoolean("ftp.tls.required", tlsRequired);
        p.putBoolean("ftp.tls.data.required", tlsDataRequired);

        p.putLong("ftp.log.max.size.bytes", logMaxSizeBytes);
        p.putInt("ftp.log.max.backups", logMaxBackupFiles);
        try {
            p.flush();
        } catch (Exception e) {
            throw new IOException("保存配置失败：" + Util.describe(e), e);
        }
    }

    public static String normalizeTlsProtocols(String raw) {
        if (raw == null) return TLS_BOTH;
        String trimmed = raw.trim();
        if (TLS_13.equalsIgnoreCase(trimmed)) return TLS_13;
        if (TLS_12.equalsIgnoreCase(trimmed)) return TLS_12;
        return TLS_BOTH;
    }

    public void validateAndLoadTls() throws IOException {
        if (bindAddress == null || bindAddress.trim().isEmpty()) bindAddress = "127.0.0.1";
        bindAddress = bindAddress.trim();
        if (!SecurityUtil.isLiteralIp(bindAddress)) {
            throw new IOException("监听地址必须是有效的 IPv4 或 IPv6 地址：" + bindAddress);
        }
        if (controlPort < 1 || controlPort > 65535) {
            throw new IOException("控制端口应在 1 到 65535 之间。");
        }
        if (maxConnections < 1) {
            throw new IOException("最大连接数应至少为 1。");
        }
        if (maxConnectionsPerIp < 0) {
            throw new IOException("单 IP 最大连接数不能为负数。");
        }
        if (sessionTimeout < 0) {
            throw new IOException("空闲超时不能为负数。");
        }
        if (authTimeoutSeconds < 0) {
            throw new IOException("未登录超时不能为负数。");
        }
        if (passivePortMin != 0 || passivePortMax != 0) {
            if (passivePortMin < 1 || passivePortMax > 65535 || passivePortMin > passivePortMax) {
                throw new IOException("被动端口范围无效，请确保 1 ≤ 起始端口 ≤ 结束端口 ≤ 65535。");
            }
        }
        if (!passivePublicIp.isEmpty() && !SecurityUtil.isValidIpv4(passivePublicIp)) {
            throw new IOException("被动模式公网 IP 必须是有效的 IPv4 地址：" + passivePublicIp);
        }
        if (usersDatabase.isEmpty() && usersFile.isEmpty()) {
            throw new IOException("请设置用户数据库或用户文件路径。");
        }
        if (authMaxAttempts < 1 || authMaxAttempts > 1000) {
            throw new IOException("最大失败次数应在 1 到 1000 之间。");
        }
        if (authLockoutMinutes < 0 || authLockoutMinutes > 10080) {
            throw new IOException("锁定时长应在 0 到 10080 分钟之间。");
        }
        if (maxUploadMb < 0) {
            throw new IOException("单文件上传上限不能为负数。");
        }
        if (maxTransferKbps < 0) {
            throw new IOException("传输限速不能为负数。");
        }
        validateIpRules(ipFilterMode, ipAllowlist, ipBlocklist);

        sslContext = null;
        if (tlsRequired && !tlsEnabled) {
            throw new IOException("启用“仅允许加密连接”前请先启用 FTPS。");
        }
        if (tlsEnabled) {
            if (tlsKeystorePath.isEmpty()) {
                throw new IOException("启用 FTPS 时必须选择密钥库文件。");
            }
            try {
                SecurityUtil.filterTlsProtocols(
                        javax.net.ssl.SSLContext.getDefault().getSupportedSSLParameters().getProtocols(),
                        tlsProtocols);
                sslContext = loadSSLContext();
            } catch (Exception e) {
                throw new IOException("加载 TLS 配置失败：" + Util.describe(e), e);
            }
        }
    }

    private SSLContext loadSSLContext() throws Exception {
        String lower = tlsKeystorePath.toLowerCase(java.util.Locale.ROOT);
        String storeType = lower.endsWith(".jks") ? "JKS" : "PKCS12";
        KeyStore ks = KeyStore.getInstance(storeType);
        char[] password = tlsKeystorePassword.isEmpty() ? null : tlsKeystorePassword.toCharArray();
        try (FileInputStream fis = new FileInputStream(tlsKeystorePath)) {
            ks.load(fis, password);
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, password == null ? new char[0] : password);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }

    public String getBindAddress() { return bindAddress; }
    public InetAddress getBindInetAddress() throws IOException {
        return InetAddress.getByName(bindAddress);
    }
    public int getControlPort() { return controlPort; }
    public String getRootDirectory() { return rootDirectory; }
    public String getUsersFile() { return usersFile; }
    public String getUsersDatabase() { return usersDatabase; }
    public int getMaxConnections() { return maxConnections; }
    public int getMaxConnectionsPerIp() { return maxConnectionsPerIp; }
    public long getSessionTimeout() { return sessionTimeout; }
    public int getAuthTimeoutSeconds() { return authTimeoutSeconds; }
    public boolean isVerboseLogging() { return verboseLogging; }

    public void setBindAddress(String bindAddress) { this.bindAddress = bindAddress == null ? "127.0.0.1" : bindAddress.trim(); }
    public void setControlPort(int controlPort) { this.controlPort = controlPort; }
    public void setRootDirectory(String rootDirectory) { this.rootDirectory = rootDirectory == null ? "" : rootDirectory.trim(); }
    public void setUsersFile(String usersFile) { this.usersFile = usersFile == null ? "" : usersFile.trim(); }
    public void setUsersDatabase(String usersDatabase) { this.usersDatabase = usersDatabase == null ? "" : usersDatabase.trim(); }
    public void setMaxConnections(int maxConnections) { this.maxConnections = maxConnections; }
    public void setMaxConnectionsPerIp(int maxConnectionsPerIp) { this.maxConnectionsPerIp = maxConnectionsPerIp; }
    public void setSessionTimeout(long sessionTimeout) { this.sessionTimeout = sessionTimeout; }
    public void setAuthTimeoutSeconds(int authTimeoutSeconds) { this.authTimeoutSeconds = authTimeoutSeconds; }
    public void setVerboseLogging(boolean verboseLogging) { this.verboseLogging = verboseLogging; }

    public int getPassivePortMin() { return passivePortMin; }
    public int getPassivePortMax() { return passivePortMax; }
    public String getPassivePublicIp() { return passivePublicIp; }
    public void setPassivePublicIp(String passivePublicIp) { this.passivePublicIp = passivePublicIp == null ? "" : passivePublicIp.trim(); }
    public void setPassivePortRange(int min, int max) {
        this.passivePortMin = min;
        this.passivePortMax = max;
    }

    public boolean isAuthThrottleEnabled() { return authThrottleEnabled; }
    public int getAuthMaxAttempts() { return authMaxAttempts; }
    public int getAuthLockoutMinutes() { return authLockoutMinutes; }
    public boolean isPassiveIpCheck() { return passiveIpCheck; }
    public boolean isActiveModeAllowed() { return activeModeAllowed; }
    public boolean isSymlinkDeny() { return symlinkDeny; }
    public boolean isPasswordPolicyEnabled() { return passwordPolicyEnabled; }
    public int getMaxUploadMb() { return maxUploadMb; }
    public long getMaxUploadBytes() { return maxUploadMb <= 0 ? 0L : maxUploadMb * 1024L * 1024L; }
    public int getMaxTransferKbps() { return maxTransferKbps; }
    public String getIpFilterMode() { return ipFilterMode; }
    public boolean isIpFilterEnabled() { return !IP_FILTER_NONE.equals(ipFilterMode); }
    public boolean isIpAllowlistEnabled() { return IP_FILTER_ALLOW.equals(ipFilterMode); }
    public boolean isIpBlocklistEnabled() { return IP_FILTER_BLOCK.equals(ipFilterMode); }
    public String getIpAllowlist() { return ipAllowlist; }
    public String getIpBlocklist() { return ipBlocklist; }

    public void setAuthThrottleEnabled(boolean v) { this.authThrottleEnabled = v; }
    public void setAuthMaxAttempts(int v) { this.authMaxAttempts = v; }
    public void setAuthLockoutMinutes(int v) { this.authLockoutMinutes = v; }
    public void setPassiveIpCheck(boolean v) { this.passiveIpCheck = v; }
    public void setActiveModeAllowed(boolean v) { this.activeModeAllowed = v; }
    public void setSymlinkDeny(boolean v) { this.symlinkDeny = v; }
    public void setPasswordPolicyEnabled(boolean v) { this.passwordPolicyEnabled = v; }
    public void setMaxUploadMb(int v) { this.maxUploadMb = v; }
    public void setMaxTransferKbps(int v) { this.maxTransferKbps = v; }
    public void setIpFilterMode(String mode) { this.ipFilterMode = normalizeIpFilterMode(mode); }
    public void setIpAllowlist(String v) { this.ipAllowlist = v == null ? "" : v.trim(); }
    public void setIpBlocklist(String v) { this.ipBlocklist = v == null ? "" : v.trim(); }

    public boolean isTlsEnabled() { return tlsEnabled; }
    public String getTlsKeystorePath() { return tlsKeystorePath; }
    public String getTlsKeystorePassword() { return tlsKeystorePassword; }
    public String getTlsProtocols() { return tlsProtocols; }
    public boolean isTlsRequired() { return tlsRequired; }
    public boolean isTlsDataRequired() { return tlsDataRequired; }
    public SSLContext getSslContext() { return sslContext; }

    public void setTlsEnabled(boolean v) { this.tlsEnabled = v; }
    public void setTlsKeystorePath(String v) { this.tlsKeystorePath = v == null ? "" : v.trim(); }
    public void setTlsKeystorePassword(String v) { this.tlsKeystorePassword = v == null ? "" : v; }
    public void setTlsProtocols(String v) { this.tlsProtocols = normalizeTlsProtocols(v); }
    public void setTlsRequired(boolean v) { this.tlsRequired = v; }
    public void setTlsDataRequired(boolean v) { this.tlsDataRequired = v; }

    public long getLogMaxSizeBytes() { return logMaxSizeBytes; }
    public int getLogMaxBackupFiles() { return logMaxBackupFiles; }
}
