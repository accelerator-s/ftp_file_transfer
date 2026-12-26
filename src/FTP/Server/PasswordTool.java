package FTP.Server;

import FTP.Util.AppPaths;
import FTP.Util.Util;
import org.mindrot.jbcrypt.BCrypt;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 管理 FTP 用户的命令行工具。
 * 用 bcrypt 计算密码哈希值，并可将用户记录追加到文件中。
 * <p>
 * 用法
 * <pre>
 *   java -cp "bin:lib/commons-net-3.11.1.jar:lib/jbcrypt-0.4.jar" FTP.Server.PasswordTool adduser &lt;用户名&gt; &lt;密码&gt; &lt;BASICO|INTERMEDIO|ADMINISTRADOR&gt; [users.txt]
 *   java ... FTP.Server.PasswordTool hash &lt;密码&gt;
 * </pre>
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public class PasswordTool {

    public static void main(String[] args) {
        if (args.length == 0) {
            printUsage();
            return;
        }
        String cmd = args[0].toLowerCase();
        if ("adduser".equals(cmd)) {
            if (args.length < 4) {
                System.err.println("用法：adduser <用户名> <密码> <BASICO|INTERMEDIO|ADMINISTRADOR> [用户文件路径]");
                return;
            }
            String username = args[1];
            String password = args[2];
            String profileStr = args[3].toUpperCase();
            String usersPath = args.length > 4 ? args[4] : AppPaths.defaultUsersFile();
            addUser(username, password, profileStr, usersPath);
        } else if ("hash".equals(cmd)) {
            if (args.length < 2) {
                System.err.println("用法：hash <密码>");
                return;
            }
            System.out.println(BCrypt.hashpw(args[1], BCrypt.gensalt(12)));
        } else {
            printUsage();
        }
    }

    private static void printUsage() {
        System.out.println("PasswordTool - FTP 用户管理（bcrypt）");
        System.out.println();
        System.out.println("  adduser <用户名> <密码> <BASICO|INTERMEDIO|ADMINISTRADOR> [用户文件路径]");
        System.out.println("    将用户及其密码哈希值写入用户文件。");
        System.out.println();
        System.out.println("  hash <密码>");
        System.out.println("    输出密码的 bcrypt 哈希值，供手动使用。");
    }

    private static void addUser(String username, String password, String profileStr, String usersPath) {
        UserProfile profile;
        try {
            profile = UserProfile.valueOf(profileStr);
        } catch (IllegalArgumentException e) {
            System.err.println("角色无效，请使用 BASICO、INTERMEDIO 或 ADMINISTRADOR。");
            return;
        }
        if (!FTP.Util.SecurityUtil.isValidUsername(username)) {
            System.err.println("用户名无效（1-64 字符，不能包含英文冒号或控制字符）。");
            return;
        }
        String pwErr = FTP.Util.SecurityUtil.validatePassword(username, password);
        if (pwErr != null) {
            System.err.println(pwErr);
            return;
        }
        String hash = BCrypt.hashpw(password, BCrypt.gensalt(12));
        String line = username.trim() + ":" + hash + ":" + profile.name();

        Path path = Paths.get(usersPath);
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
                FTP.Util.SecurityUtil.restrictToOwner(path.getParent(), true);
            }
            if (!Files.exists(path)) {
                Files.write(path, (line + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
            } else {
                List<String> lines = new ArrayList<>(Files.readAllLines(path));
                boolean found = false;
                for (int i = 0; i < lines.size(); i++) {
                    String l = lines.get(i).trim();
                    if (l.isEmpty() || l.startsWith("#")) continue;
                    String[] parts = l.split(":", 3);
                    if (parts.length >= 1 && parts[0].trim().equals(username.trim())) {
                        lines.set(i, line);
                        found = true;
                        break;
                    }
                }
                if (!found) lines.add(line);
                Files.write(path, lines);
            }
            FTP.Util.SecurityUtil.restrictToOwner(path, false);
            System.out.println("用户“" + username.trim() + "”已写入 " + path.toAbsolutePath());
        } catch (IOException e) {
            System.err.println("无法写入 " + usersPath + ": " + Util.describe(e));
        }
    }
}
