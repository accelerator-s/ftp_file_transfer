package FTP.Server;

import FTP.Util.Util;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 在 SQLite 中存储用户信息，首次使用时自动建表。
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public class SqliteUserStore implements UserStore {

    public static final String TABLE = "ftp_users";
    public static final String CREATE_TABLE =
        "CREATE TABLE IF NOT EXISTS " + TABLE + " ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
            + "username TEXT UNIQUE NOT NULL, "
            + "password_hash TEXT NOT NULL, "
            + "profile TEXT NOT NULL CHECK(profile IN ('BASICO','INTERMEDIO','ADMINISTRADOR')), "
            + "enabled INTEGER NOT NULL DEFAULT 1, "
            + "created_at TEXT)";

    private final String dbPath;

    public SqliteUserStore(String dbPath) {
        this.dbPath = dbPath;
    }

    /**
     * 服务端启动时调用，确保数据库和用户表存在。
     *
     * @throws SQLException 无法创建或打开数据库或用户表
     */
    public void initSchema() throws SQLException {
        File dbFile = new File(dbPath).getAbsoluteFile();
        File parent = dbFile.getParentFile();
        if (parent != null) {
            if (!parent.exists()) parent.mkdirs();
            FTP.Util.SecurityUtil.restrictToOwner(parent.toPath(), true);
        }
        try (Connection conn = getConnection()) {
            try (Statement st = conn.createStatement()) {
                st.execute(CREATE_TABLE);
                try {
                    st.execute("PRAGMA journal_mode=WAL");
                } catch (SQLException ignored) {
                    // 部分文件系统不支持 WAL，回退默认日志模式 + busy_timeout
                }
            }
        }
        FTP.Util.SecurityUtil.restrictToOwner(dbFile.toPath(), false);
    }

    @Override
    public UserInfo findByUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            return null;
        }
        String sql = "SELECT password_hash, profile, enabled FROM " + TABLE + " WHERE username = ?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                String hash = rs.getString(1);
                String profileStr = rs.getString(2);
                int enabled = rs.getInt(3);
                UserProfile profile;
                try {
                    profile = UserProfile.valueOf(profileStr);
                } catch (IllegalArgumentException e) {
                    return null;
                }
                return new UserInfo(username.trim(), hash, profile, enabled != 0);
            }
        } catch (SQLException e) {
            FTP.Util.FileLogger.error("SQLite 查询用户失败：" + Util.describe(e));
            return null;
        }
    }

    private Connection getConnection() throws SQLException {
        Connection conn = DriverManager.getConnection("jdbc:sqlite:" + new File(dbPath).getAbsolutePath());
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA busy_timeout=5000");
        }
        return conn;
    }
}
