package FTP.Util;

/**
 * 在控制台输出彩色消息的工具类。
 * <p>
 * 使用 ANSI 转义序列区分消息类型，
 * 例如用红色显示错误，用绿色显示成功提示。
 * <p>
 * 通过静态方法统一设置输出颜色，
 * 方便在控制台中辨认不同类型的消息。
 *
 * @author Eduardo Díaz Sánchez
 * @version 1.0
 */
public class Util {
    /** 将常见的系统错误转成中文。遇到未识别的错误时保留原始诊断信息。 */
    public static String describe(Exception error) {
        if (error instanceof java.net.BindException) return "无法绑定地址，请检查端口是否被占用";
        if (error instanceof java.net.ConnectException) return "无法连接到服务器，请检查地址和端口";
        if (error instanceof java.net.UnknownHostException) return "无法解析服务器地址";
        if (error instanceof java.net.SocketTimeoutException) return "连接或读写超时";
        if (error instanceof java.net.NoRouteToHostException) return "无法访问目标主机";
        if (error instanceof javax.net.ssl.SSLHandshakeException) return "TLS 握手失败，请检查证书和协议设置";
        if (error instanceof java.io.FileNotFoundException) return "找不到文件或没有访问权限";
        String message = error.getMessage();
        if (message == null || message.isEmpty()) return "未知错误（" + error.getClass().getSimpleName() + "）";
        if (error instanceof java.sql.SQLException) {
            if (message.contains("UNIQUE constraint failed: ftp_users.username")) return "用户名已存在";
            if (message.contains("SQLITE_BUSY")) return "数据库正忙，请稍后重试";
            if (message.contains("SQLITE_NOTADB")) return "所选文件不是 SQLite 数据库";
            if (message.contains("SQLITE_CANTOPEN")) return "无法打开数据库，请检查路径和访问权限";
        }
        if ("Connection reset".equals(message)) return "对方已重置连接";
        if ("Socket closed".equals(message)) return "连接已关闭";
        if ("Broken pipe".equals(message)) return "对方已断开连接";
        String type = error.getClass().getSimpleName();
        if ("FTPConnectionClosedException".equals(type) || error instanceof java.io.EOFException) {
            return "服务器已关闭连接，请稍后重试";
        }
        if ("MalformedServerReplyException".equals(type)) {
            return "服务器响应格式异常";
        }
        // 防止来自其他途径的 4xx/5xx FTP 错误行泄漏前置三位状态码
        if (message.matches("^[45]\\d{2}[ -].+")) {
            return message.replaceFirst("^[45]\\d{2}[ -]+", "").trim();
        }
        return message;
    }

	/** 红色的 ANSI 转义序列 */
    private static final String ANSI_RED = "\u001B[31m";

	/** 绿色的 ANSI 转义序列 */
    private static final String ANSI_GREEN = "\u001B[32m";

	/** 黄色的 ANSI 转义序列 */
    private static final String ANSI_YELLOW = "\u001B[33m";

	/** 恢复默认颜色的 ANSI 转义序列 */
    private static final String ANSI_RESET = "\u001B[0m";

    /**
     * 在控制台用红色输出消息。
     * 用于错误或严重警告。
     *
     * @param message 要输出的消息
     */
    public static void printRedColor(String message) {
        System.out.println(ANSI_RED + message + ANSI_RESET);
    }
    
    /**
     * 在控制台用绿色输出消息。
     * 用于成功或确认提示。
     *
     * @param message 要输出的消息
     */
    public static void printGreenColor(String message) {
        System.out.println(ANSI_GREEN + message + ANSI_RESET);
    }

    /**
     * 在控制台用黄色输出消息。
     * 用于警告或重要提示。
     *
     * @param message 要输出的消息
     */
    public static void printYellowColor(String message) {
        System.out.println(ANSI_YELLOW + message + ANSI_RESET);
    }

    /**
     * 将错误信息写入标准错误流（System.err）。
     * 立即刷新缓冲区，
     * 让消息及时显示在控制台上。
     *
     * @param messsage 要输出的错误信息
     */
    public static void printErrorColor(String messsage) {
        System.err.println(messsage);
        System.err.flush();
    }
}
