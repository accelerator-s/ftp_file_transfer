package FTP.Client;

import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/** FTP 客户端本地偏好设置，通过 Java Preferences 持久化，不依赖外部配置文件。 */
final class ClientPrefs {
    private static final String KEY_INITIALIZED = "client.initialized";
    private static final String KEY_HOST = "client.default.host";
    private static final String KEY_PORT = "client.default.port";
    private static final String KEY_USER = "client.default.user";
    private static final String KEY_PASSIVE = "client.default.passive";
    private static final String KEY_TLS = "client.default.tls";
    private static final String KEY_SHOW_LOG = "client.show.log";
    private static final String KEY_COMPACT = "client.compact.list";
    private static final String KEY_REMEMBER_PWD = "client.remember.password";
    private static final String KEY_PWD_ENC = "client.default.password.enc";
    private static final String KEY_AUTO_CONNECT = "client.auto.connect";
    private static final String KEY_PREVIEW_EXTERNAL = "client.preview.office.external";
    private static final String KEY_PREVIEW_MAX_MB = "client.preview.max.mb";

    String defaultHost = "127.0.0.1";
    int defaultPort = 2121;
    String defaultUser = "";
    boolean passiveMode = true;
    boolean tlsEnabled = false;
    boolean showLog = false;
    boolean compactList = false;
    boolean rememberPassword = false;
    String savedPassword = "";
    boolean autoConnect = false;
    boolean previewOfficeExternal = false;
    int previewMaxMb = 20;

    private static Preferences node() {
        return Preferences.userNodeForPackage(ClientGUI.class);
    }

    static boolean isInitialized() {
        return node().getBoolean(KEY_INITIALIZED, false);
    }

    static void markInitialized() {
        Preferences p = node();
        p.putBoolean(KEY_INITIALIZED, true);
        try {
            p.flush();
        } catch (Exception ignored) {}
    }

    static ClientPrefs load() {
        Preferences p = node();
        ClientPrefs cfg = new ClientPrefs();
        cfg.defaultHost = p.get(KEY_HOST, "127.0.0.1").trim();
        if (cfg.defaultHost.isEmpty()) cfg.defaultHost = "127.0.0.1";
        int port = p.getInt(KEY_PORT, 2121);
        cfg.defaultPort = (port >= 1 && port <= 65535) ? port : 2121;
        cfg.defaultUser = p.get(KEY_USER, "").trim();
        cfg.passiveMode = p.getBoolean(KEY_PASSIVE, true);
        cfg.tlsEnabled = p.getBoolean(KEY_TLS, false);
        cfg.showLog = p.getBoolean(KEY_SHOW_LOG, false);
        cfg.compactList = p.getBoolean(KEY_COMPACT, false);
        cfg.rememberPassword = p.getBoolean(KEY_REMEMBER_PWD, false);
        cfg.autoConnect = p.getBoolean(KEY_AUTO_CONNECT, false);
        cfg.previewOfficeExternal = p.getBoolean(KEY_PREVIEW_EXTERNAL, false);
        int maxMb = p.getInt(KEY_PREVIEW_MAX_MB, 20);
        cfg.previewMaxMb = (maxMb >= 1 && maxMb <= 200) ? maxMb : 20;
        if (cfg.rememberPassword) {
            cfg.savedPassword = PasswordVault.decrypt(p.get(KEY_PWD_ENC, ""));
        } else {
            cfg.savedPassword = "";
        }
        return cfg;
    }

    void save() {
        Preferences p = node();
        String host = defaultHost == null || defaultHost.trim().isEmpty() ? "127.0.0.1" : defaultHost.trim();
        int port = (defaultPort >= 1 && defaultPort <= 65535) ? defaultPort : 2121;
        p.put(KEY_HOST, host);
        p.putInt(KEY_PORT, port);
        p.put(KEY_USER, defaultUser == null ? "" : defaultUser.trim());
        p.putBoolean(KEY_PASSIVE, passiveMode);
        p.putBoolean(KEY_TLS, tlsEnabled);
        p.putBoolean(KEY_SHOW_LOG, showLog);
        p.putBoolean(KEY_COMPACT, compactList);
        p.putBoolean(KEY_REMEMBER_PWD, rememberPassword);
        p.putBoolean(KEY_AUTO_CONNECT, autoConnect);
        p.putBoolean(KEY_PREVIEW_EXTERNAL, previewOfficeExternal);
        p.putInt(KEY_PREVIEW_MAX_MB, Math.max(1, Math.min(200, previewMaxMb)));
        if (rememberPassword) {
            putEncrypted(p, KEY_PWD_ENC, savedPassword);
        } else {
            savedPassword = "";
            p.remove(KEY_PWD_ENC);
        }
        flush(p);
    }

    static List<ServerLogin> savedServers() {
        Preferences servers = node().node("servers");
        List<ServerLogin> logins = new ArrayList<>();
        int count = servers.getInt("count", 0);
        for (int i = 0; i < count; i++) logins.add(ServerLogin.read(servers.node(String.valueOf(i))));
        return logins;
    }

    static void saveServers(List<ServerLogin> logins) {
        Preferences servers = node().node("servers");
        int count = servers.getInt("count", 0);
        for (int i = 0; i < logins.size(); i++) logins.get(i).write(servers.node(String.valueOf(i)));
        for (int i = logins.size(); i < count; i++) {
            try {
                servers.node(String.valueOf(i)).removeNode();
            } catch (java.util.prefs.BackingStoreException ex) {
                throw new IllegalStateException("无法删除连接信息。", ex);
            }
        }
        servers.putInt("count", logins.size());
        flush(servers);
    }

    private static void putEncrypted(Preferences p, String key, String value) {
        if (value == null || value.isEmpty()) {
            p.remove(key);
        } else {
            p.put(key, PasswordVault.encrypt(value));
        }
    }

    private static void flush(Preferences p) {
        try {
            p.flush();
        } catch (Exception ignored) {}
    }
}
