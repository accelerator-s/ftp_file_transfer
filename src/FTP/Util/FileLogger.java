package FTP.Util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * FTP 服务端的文件日志。
 * <p>
 * 将重要事件写入日志文件，便于审计和调试。
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public class FileLogger {
    private static final String LOG_DIR = AppPaths.defaultLogDir();
    private static final File LOG_FILE_REF = AppPaths.defaultLogFile();
    private static final String LOG_FILE = LOG_FILE_REF.getPath();
    private static final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    private static boolean enabled = true;
    /** 为 false 时跳过逐条命令等详细记录 */
    private static boolean verbose = true;
    /** 单个日志文件的大小上限，单位为字节，0 表示不轮转 */
    private static long maxFileSizeBytes = 0;
    /** 保留的日志备份数，0 表示只保留当前文件 */
    private static int maxBackupFiles = 3;

    public static File getLogFile() {
        return LOG_FILE_REF;
    }

    /**
     * 初始化日志，目录不存在时自动创建。
     */
    public static void initialize() {
        File logDir = new File(LOG_DIR);
        if (!logDir.exists()) {
            logDir.mkdirs();
        }
        SecurityUtil.restrictToOwner(logDir.toPath(), true);
        SecurityUtil.restrictToOwner(new File(LOG_FILE).toPath(), false);
    }

    /**
     * 按文件大小设置日志轮转策略。
     *
     * @param maxBytes 文件大小上限，单位为字节，0 表示禁用轮转
     * @param backupCount 保留的备份文件数
     */
    public static void setRotation(long maxBytes, int backupCount) {
        maxFileSizeBytes = maxBytes;
        maxBackupFiles = Math.max(0, backupCount);
    }

    private static void rotateIfNeeded() {
        if (maxFileSizeBytes <= 0) return;
        File f = new File(LOG_FILE);
        if (!f.exists() || f.length() < maxFileSizeBytes) return;
        try {
            for (int i = maxBackupFiles; i >= 1; i--) {
                File old = new File(LOG_FILE + "." + i);
                if (i == 1) {
                    File current = new File(LOG_FILE);
                    if (current.exists()) {
                        current.renameTo(old);
                        SecurityUtil.restrictToOwner(old.toPath(), false);
                    }
                } else {
                    File prev = new File(LOG_FILE + "." + (i - 1));
                    if (prev.exists()) {
                        prev.renameTo(old);
                        SecurityUtil.restrictToOwner(old.toPath(), false);
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    /**
     * 向日志文件写入一条消息。
     *
     * @param message 要记录的消息
     */
    public static synchronized void log(String message) {
        if (!enabled) return;

        File logDir = new File(LOG_DIR);
        if (!logDir.exists()) {
            logDir.mkdirs();
        }
        rotateIfNeeded();
        File logFile = new File(LOG_FILE);
        boolean created = !logFile.exists();
        try (OutputStreamWriter fw = new OutputStreamWriter(new FileOutputStream(logFile, true), StandardCharsets.UTF_8);
             PrintWriter pw = new PrintWriter(fw)) {
            String timestamp = dateFormat.format(new Date());
            pw.println("[" + timestamp + "] " + SecurityUtil.sanitizeSingleLine(message));
        } catch (IOException e) {
            System.err.println("⚠ 写入日志失败：" + Util.describe(e));
        }
        if (created) SecurityUtil.restrictToOwner(logFile.toPath(), false);
    }

    /**
     * 记录一般信息。
     *
     * @param message 提示信息
     */
    public static void info(String message) {
        log("[信息] " + message);
    }

    /**
     * 记录错误。
     *
     * @param message 错误信息
     */
    public static void error(String message) {
        log("[错误] " + message);
    }

    /**
     * 记录警告。
     *
     * @param message 警告信息
     */
    public static void warning(String message) {
        log("[警告] " + message);
    }

    private static String formatActor(String username) {
        if (username == null) return "未登录客户端";
        String u = username.trim();
        return u.isEmpty() || "-".equals(u) ? "未登录客户端" : "用户 " + u;
    }

    private static String formatSource(String clientAddress) {
        if (clientAddress == null) return "";
        String ip = clientAddress.trim();
        return ip.isEmpty() || "-".equals(ip) ? "" : "来自 " + ip + " 的";
    }

    private static String joinSubject(String source, String username, String rest) {
        String actor = formatActor(username);
        String gap = actor.startsWith("用户 ") ? " " : "";
        return source + actor + gap + rest;
    }

    private static String formatAudit(String username, String clientAddress, String action, String detail) {
        String source = formatSource(clientAddress);
        String act = action == null ? "" : action.trim();
        String info = detail == null ? "" : detail.trim();
        switch (act) {
            case "STOR":
                return joinSubject(source, username, "上传了文件“" + info + "”");
            case "DELE":
                return joinSubject(source, username, "删除了文件“" + info + "”");
            case "MKD":
                return joinSubject(source, username, "创建了文件夹“" + info + "”");
            case "RMD":
                return joinSubject(source, username, "删除了文件夹“" + info + "”");
            case "RNFR":
                return joinSubject(source, username, "准备重命名“" + info + "”");
            case "RNTO":
                return joinSubject(source, username, "将项目重命名为“" + info + "”");
            case "PERM_DENIED":
                return joinSubject(source, username, "因权限不足被拒绝执行" + (info.isEmpty() ? "该操作" : "命令 " + info));
            case "PATH_DENIED":
                return joinSubject(source, username, "因路径不合法被拒绝访问：" + info);
            case "QUOTA_EXCEEDED":
                return joinSubject(source, username, "上传文件超过大小限制：" + info);
            case "PORT_DENIED":
                return joinSubject(source, username, "被拒绝通过主动模式连接 " + info);
            case "DATA_IP_DENIED":
                return joinSubject(source, username, "的被动数据连接被拒绝，来源地址为 " + info);
            case "IP_DENIED":
                return (source.isEmpty() ? "客户端" : source + "客户端") + "因 IP 访问规则被拒绝连接";
            default:
                return joinSubject(source, username, "执行了 " + act + (info.isEmpty() ? "" : "：" + info));
        }
    }

    /**
     * 仅在启用详细日志时记录 FTP 命令。
     *
     * @param username 用户名
     * @param command 已执行的命令
     */
    public static void logCommand(String username, String command) {
        if (verbose) log("[命令] " + joinSubject("", username, "执行了命令 " + command));
    }

    /**
     * 开关详细日志，包括逐条命令记录。
     *
     * @param v 为 true 时记录详细日志
     */
    public static void setVerbose(boolean v) {
        verbose = v;
    }

    /**
     * 记录客户端连接。
     *
     * @param clientAddress 客户端地址
     */
    public static void logConnection(String clientAddress) {
        log("[连接] 来自 " + clientAddress + " 的客户端已连接");
    }

    /**
     * 记录客户端断开连接。
     *
     * @param username 用户名
     * @param clientAddress 客户端地址
     */
    public static void logDisconnection(String username, String clientAddress) {
        logDisconnection(username, clientAddress, null);
    }

    /**
     * 记录客户端断开连接及原因。
     *
     * @param username 用户名
     * @param clientAddress 客户端地址
     * @param reason 断开原因（可选）
     */
    public static void logDisconnection(String username, String clientAddress, String reason) {
        String detail = (reason == null || reason.trim().isEmpty()) ? "" : "（" + reason.trim() + "）";
        log("[断开] " + joinSubject(formatSource(clientAddress), username, "已断开连接" + detail));
    }

    /**
     * 记录一次身份验证。
     *
     * @param username 用户名
     * @param success 身份验证是否成功
     */
    public static void logAuth(String username, boolean success) {
        log("[登录] 用户 " + username + (success ? " 登录成功" : " 登录失败"));
    }

    /**
     * 记录因登录失败次数超限而被拒的请求。
     *
     * @param clientAddress 客户端 IP 地址
     */
    public static void logAuthBlocked(String clientAddress) {
        log("[登录] 来自 " + clientAddress + " 的登录失败次数已达上限，已暂时禁止登录");
    }

    /**
     * 记录敏感命令或被拒绝的操作，供审计使用。
     *
     * @param username 用户名，未登录时用短横线代替
     * @param clientAddress 客户端 IP 地址
     * @param action 操作类型（STOR、DELE、RMD、MKD、RNFR、RNTO、PERM_DENIED、PATH_DENIED）
     * @param detail 文件名等详细信息，不含密码
     */
    public static void logAudit(String username, String clientAddress, String action, String detail) {
        log("[审计] " + formatAudit(username, clientAddress, action, detail));
    }

    /**
     * 启用或关闭日志记录。
     *
     * @param enable 为 true 时启用，为 false 时关闭
     */
    public static void setEnabled(boolean enable) {
        enabled = enable;
    }
}
