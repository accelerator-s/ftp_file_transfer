package FTP.Server;

import FTP.Util.AppPaths;
import FTP.Util.Util;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 从 users.txt 读取用户记录（username:bcryptHash:profile），
 * 写入 SQLite。数据库或表不存在时会自动创建。
 * <p>
 * 用法
 * <pre>
 *   java ... FTP.Server.MigrateUsersToDb [users.txt 路径] [输出数据库路径]
 * </pre>
 * 省略输出路径时，使用应用偏好设置中的用户数据库路径。
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public class MigrateUsersToDb {

    private static final String TABLE = SqliteUserStore.TABLE;
    private static final String CREATE_TABLE = SqliteUserStore.CREATE_TABLE;

    public static void main(String[] args) {
        String txtPath = args.length >= 1 ? args[0] : AppPaths.defaultUsersFile();
        String dbPath;
        if (args.length >= 2) {
            dbPath = args[1];
        } else {
            try {
                ServerConfig cfg = new ServerConfig();
                cfg.loadFromPreferences();
                dbPath = cfg.getUsersDatabase().trim();
                if (dbPath.isEmpty()) dbPath = AppPaths.defaultUsersDatabase();
            } catch (IOException e) {
                dbPath = AppPaths.defaultUsersDatabase();
            }
        }

        File txtFile = new File(txtPath);
        if (!txtFile.exists() || !txtFile.isFile()) {
            System.err.println("找不到用户文件：" + txtPath);
            return;
        }

        File dbFile = new File(dbPath);
        if (!dbFile.exists()) {
            File parent = dbFile.getAbsoluteFile().getParentFile();
            if (parent != null) {
                parent.mkdirs();
                FTP.Util.SecurityUtil.restrictToOwner(parent.toPath(), true);
            }
        }

        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath())) {
            try (Statement st = conn.createStatement()) {
                st.execute(CREATE_TABLE);
            }
            String sql = "INSERT OR REPLACE INTO " + TABLE + " (username, password_hash, profile, enabled, created_at) VALUES (?, ?, ?, 1, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                int count = 0;
                int lineNo = 0;
                try (FileInputStream fis = new FileInputStream(txtFile);
                     InputStreamReader isr = new InputStreamReader(fis, StandardCharsets.UTF_8);
                     BufferedReader br = new BufferedReader(isr)) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        lineNo++;
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) continue;
                        String[] parts = line.split(":", 3);
                        if (parts.length != 3) {
                            System.err.println("已跳过第 " + lineNo + " 行（字段数不为 3）。");
                            continue;
                        }
                        String username = parts[0].trim();
                        String hash = parts[1].trim();
                        String profileStr = parts[2].trim();
                        try {
                            UserProfile.valueOf(profileStr);
                        } catch (IllegalArgumentException e) {
                            System.err.println("已跳过第 " + lineNo + " 行（角色无效）。");
                            continue;
                        }
                        if (!FTP.Util.SecurityUtil.isValidUsername(username)) {
                            System.err.println("已跳过第 " + lineNo + " 行（用户名无效）。");
                            continue;
                        }
                        ps.setString(1, username);
                        ps.setString(2, hash);
                        ps.setString(3, profileStr);
                        ps.setString(4, null);
                        ps.executeUpdate();
                        count++;
                    }
                }
                FTP.Util.SecurityUtil.restrictToOwner(dbFile.toPath(), false);
                System.out.println("已将 " + count + " 个用户迁移到 " + dbPath);
            }
        } catch (SQLException e) {
            System.err.println("SQLite 错误：" + Util.describe(e));
        } catch (IOException e) {
            System.err.println("无法读取 " + txtPath + ": " + Util.describe(e));
        }
    }
}
