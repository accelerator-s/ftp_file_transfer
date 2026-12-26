package FTP.Util;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * 解析服务端默认的可写数据目录。
 * <p>
 * 打包安装（传入 {@code -Dftp.packaged=true}）后，安装目录通常只读（如 {@code /opt}、
 * {@code /Applications} 或临时解压目录），此时默认将共享目录、SQLite 数据库与日志落到
 * 用户可写的应用数据目录；源码/JAR 直接运行时保持原有相对路径不变。
 */
public final class AppPaths {
    public static final String APP_ID = "ftp_file_transfer";
    public static final String REL_ROOT_DIR = "share";
    public static final String REL_USERS_DB = "state/ftp_users.db";
    public static final String REL_USERS_FILE = "files/users/users.txt";
    public static final String REL_LOG_DIR = "logs";

    private AppPaths() {}

    public static boolean isPackaged() {
        return Boolean.getBoolean("ftp.packaged");
    }

    public static Path dataDir() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String home = System.getProperty("user.home", ".");
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null && !localAppData.trim().isEmpty()) {
                return Paths.get(localAppData.trim(), APP_ID);
            }
            return Paths.get(home, "." + APP_ID);
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return Paths.get(home, "Library", "Application Support", APP_ID);
        }
        String xdgData = System.getenv("XDG_DATA_HOME");
        if (xdgData != null && !xdgData.trim().isEmpty()) {
            return Paths.get(xdgData.trim(), APP_ID);
        }
        return Paths.get(home, ".local", "share", APP_ID);
    }

    public static String defaultRootDirectory() {
        return isPackaged() ? dataDir().resolve(REL_ROOT_DIR).toString() : REL_ROOT_DIR;
    }

    public static String defaultUsersDatabase() {
        return isPackaged() ? dataDir().resolve("state").resolve("ftp_users.db").toString() : REL_USERS_DB;
    }

    public static String defaultUsersFile() {
        return isPackaged() ? dataDir().resolve("files").resolve("users").resolve("users.txt").toString() : REL_USERS_FILE;
    }

    public static String defaultLogDir() {
        return isPackaged() ? dataDir().resolve(REL_LOG_DIR).toString() : REL_LOG_DIR;
    }

    public static File defaultLogFile() {
        return new File(defaultLogDir(), "ftp-server.log");
    }

    /**
     * 在打包模式下，若 Preferences 中仍保存着旧的相对默认路径，则自动映射到用户数据目录，
     * 避免写入只读安装目录或临时解压目录。
     */
    public static String resolveDefault(String value, String relativeDefault, String fallback) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) return fallback;
        if (isPackaged() && !Paths.get(v).isAbsolute()) {
            String norm = v.replace('\\', '/');
            if (norm.equals(relativeDefault) || norm.equals("./" + relativeDefault)) {
                return fallback;
            }
        }
        return v;
    }
}
