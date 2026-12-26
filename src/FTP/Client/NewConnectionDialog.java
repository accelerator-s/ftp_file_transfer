package FTP.Client;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.Arrays;

import static FTP.Util.ShellIcon.SERVER_LEGACY;
import static FTP.Util.WinUI.*;

/** 新建 FTP/FTPS 连接配置对话框，遵循统一的 Windows 10 主题外观。 */
final class NewConnectionDialog extends JDialog {
    private final JTextField host;
    private final JSpinner port;
    private final JTextField user;
    private final JPasswordField password;
    private final JComboBox<String> mode;
    private final JCheckBox tls;
    private final JCheckBox rememberPwd;
    private ServerLogin result;

    NewConnectionDialog(Window owner, ClientPrefs prefs) {
        super(owner, "新建连接", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        host = field(new JTextField(prefs.defaultHost, 18));
        port = spinner(prefs.defaultPort, 1, 65535, 1);
        port.setPreferredSize(new Dimension(px(110), px(28)));
        user = field(new JTextField(prefs.defaultUser, 18));
        password = field(new JPasswordField(prefs.rememberPassword ? prefs.savedPassword : "", 18));
        mode = new JComboBox<>(new String[] {"被动模式", "主动模式"});
        mode.setSelectedIndex(prefs.passiveMode ? 0 : 1);
        handCursor(mode);
        tls = new JCheckBox("启用 FTPS", prefs.tlsEnabled);
        tls.setOpaque(false);
        tls.setToolTipText("使用 TLS 加密控制连接");
        handCursor(tls);
        rememberPwd = new JCheckBox("记住密码", prefs.rememberPassword);
        rememberPwd.setOpaque(false);
        handCursor(rememberPwd);

        JPanel form = panel(new GridBagLayout(), PAPER);
        form.setBorder(new EmptyBorder(px(16), px(20), px(12), px(20)));
        JPanel portWrap = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), PAPER);
        portWrap.add(port);
        JPanel checks = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), PAPER);
        checks.add(tls);
        checks.add(Box.createHorizontalStrut(px(18)));
        checks.add(rememberPwd);

        addFormRow(form, 0, "服务器地址", host);
        addFormRow(form, 1, "端口", portWrap);
        addFormRow(form, 2, "用户名", user);
        addFormRow(form, 3, "密码", password);
        addFormRow(form, 4, "传输模式", mode);

        GridBagConstraints cc = new GridBagConstraints();
        cc.gridx = 1;
        cc.gridy = 5;
        cc.weightx = 1;
        cc.fill = GridBagConstraints.HORIZONTAL;
        cc.insets = new Insets(px(4), 0, 0, 0);
        form.add(checks, cc);

        JPanel content = panel(new BorderLayout(), PAPER);
        content.add(form, BorderLayout.CENTER);

        JPanel buttons = panel(new FlowLayout(FlowLayout.RIGHT, px(9), px(9)), BAR);
        buttons.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, RULE));
        JButton connectBtn = dialogButton("连接", this::submit);
        buttons.add(connectBtn);
        buttons.add(dialogButton("取消", this::dispose));
        content.add(buttons, BorderLayout.SOUTH);

        setContentPane(content);
        getRootPane().setDefaultButton(connectBtn);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) {
                SwingUtilities.invokeLater(() -> {
                    if (host.getText().trim().isEmpty()) {
                        host.requestFocusInWindow();
                    } else if (user.getText().trim().isEmpty()) {
                        user.requestFocusInWindow();
                    } else if (password.getPassword().length == 0) {
                        password.requestFocusInWindow();
                    } else {
                        host.requestFocusInWindow();
                        host.selectAll();
                    }
                });
            }
        });
        styleDialog(this, SERVER_LEGACY, 440, 325);
    }

    private static void addFormRow(JPanel form, int row, String labelText, Component control) {
        GridBagConstraints lc = new GridBagConstraints();
        lc.gridx = 0;
        lc.gridy = row;
        lc.anchor = GridBagConstraints.WEST;
        lc.insets = new Insets(0, 0, px(10), px(12));
        JLabel label = new JLabel(labelText);
        label.setPreferredSize(new Dimension(px(76), px(25)));
        form.add(label, lc);

        GridBagConstraints fc = new GridBagConstraints();
        fc.gridx = 1;
        fc.gridy = row;
        fc.weightx = 1;
        fc.fill = GridBagConstraints.HORIZONTAL;
        fc.insets = new Insets(0, 0, px(10), 0);
        form.add(control, fc);
    }

    private void submit() {
        String server = host.getText().trim();
        String name = user.getText().trim();
        if (server.isEmpty() || name.isEmpty()) {
            error(this, "请填写服务器地址和用户名。");
            return;
        }
        int p = spinnerValue(port);
        if (p < 1 || p > 65535) {
            error(this, "端口应在 1 到 65535 之间。");
            return;
        }
        char[] passChars = password.getPassword();
        String pass = new String(passChars);
        Arrays.fill(passChars, '\0');
        result = new ServerLogin(server, p, name, pass,
                mode.getSelectedIndex() == 0, tls.isSelected(), rememberPwd.isSelected());
        dispose();
    }

    ServerLogin prompt() {
        setVisible(true);
        return result;
    }
}
