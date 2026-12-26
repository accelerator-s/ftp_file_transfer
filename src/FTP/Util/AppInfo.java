package FTP.Util;

import javax.swing.*;
import java.awt.*;

/** 应用元信息与“关于”对话框。 */
public final class AppInfo {
    public static final String NAME = "FTP文件传输助手";
    public static final String AUTHOR = "github@accelerator-s";
    /** 仅在未打包运行（无法读取 JAR Manifest 的 Implementation-Version）时使用。 */
    private static final String DEFAULT_VERSION = "1.0.0";
    public static final String VERSION = resolveVersion();

    private AppInfo() {}

    private static String resolveVersion() {
        Package pkg = AppInfo.class.getPackage();
        String impl = pkg != null ? pkg.getImplementationVersion() : null;
        String raw = (impl != null && !impl.trim().isEmpty()) ? impl.trim() : DEFAULT_VERSION;
        return raw.startsWith("v") || raw.startsWith("V") ? raw : "v" + raw;
    }

    public static void showAbout(Component parent, String role, ShellIcon icon) {
        String message = NAME + " - " + role
                + "\n作者：" + AUTHOR
                + "\n版本：" + VERSION;
        JOptionPane.showMessageDialog(parent, message, "关于",
                JOptionPane.PLAIN_MESSAGE, icon.icon(WinUI.px(34)));
    }
}
