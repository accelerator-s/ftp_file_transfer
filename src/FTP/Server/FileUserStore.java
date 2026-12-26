package FTP.Server;

import FTP.Util.Util;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 从 TXT 文件读取用户信息，每行格式为 username:bcryptHash:profile。
 * 未设置 ftp.users.database 时兼容旧版文件，所有账号均视为已启用。
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public class FileUserStore implements UserStore {

    private final String filePath;

    public FileUserStore(String filePath) {
        this.filePath = filePath;
    }

    @Override
    public UserInfo findByUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            return null;
        }
        File file = new File(filePath);
        if (!file.exists() || !file.isFile()) {
            return null;
        }
        try (FileInputStream fis = new FileInputStream(file);
             InputStreamReader isr = new InputStreamReader(fis, StandardCharsets.UTF_8);
             BufferedReader br = new BufferedReader(isr)) {
            String line;
            int lineNo = 0;
            while ((line = br.readLine()) != null) {
                lineNo++;
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split(":", 3);
                if (parts.length != 3) {
                    FTP.Util.FileLogger.warning("用户文件第 " + lineNo + " 行格式有误，应包含三个字段。");
                    continue;
                }
                String u = parts[0].trim();
                String hash = parts[1].trim();
                String profileStr = parts[2].trim();
                if (!u.equals(username.trim())) {
                    continue;
                }
                UserProfile profile;
                try {
                    profile = UserProfile.valueOf(profileStr);
                } catch (IllegalArgumentException e) {
                    FTP.Util.FileLogger.warning("用户文件第 " + lineNo + " 行存在无效的用户角色。");
                    return null;
                }
                return new UserInfo(u, hash, profile, true);
            }
        } catch (IOException e) {
            FTP.Util.FileLogger.error("读取用户文件失败：" + Util.describe(e));
        }
        return null;
    }
}
