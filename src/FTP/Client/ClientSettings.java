package FTP.Client;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

import static FTP.Util.ShellIcon.*;
import static FTP.Util.WinUI.*;

/** 客户端偏好设置窗口，采用统一主题外观，支持随时重新唤起配置向导。 */
final class ClientSettings {
    private final ClientPrefs current;
    private final Runnable launchWizard;
    private boolean saved;
    private boolean wizardRequested;

    ClientSettings(ClientPrefs current, Runnable launchWizard) {
        this.current = current;
        this.launchWizard = launchWizard;
    }

    private static JPanel formRow(String label, Component control) {
        JPanel line = panel(new BorderLayout(px(8), 0), null);
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(px(120), px(26)));
        line.add(l, BorderLayout.WEST);
        line.add(control, BorderLayout.CENTER);
        return line;
    }

    private static JPanel page(JTabbedPane pages, String title) {
        JPanel p = pad(panel(new GridLayout(0, 1, 0, px(10)), PAPER), 16, 18);
        JPanel holder = panel(new BorderLayout(), PAPER);
        holder.add(p, BorderLayout.NORTH);
        JScrollPane sc = scroll(holder);
        sc.getViewport().setBackground(PAPER);
        pages.addTab(title, sc);
        return p;
    }

    boolean edit(Window owner) {
        JTabbedPane pages = new JTabbedPane();

        JTextField hostField = field(new JTextField(current.defaultHost));
        JSpinner portSpin = spinner(current.defaultPort, 1, 65535, 1);
        portSpin.setPreferredSize(new Dimension(px(110), px(25)));
        JPanel portWrap = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        portWrap.add(portSpin);
        JTextField userField = field(new JTextField(current.defaultUser));
        JPasswordField passField = field(new JPasswordField(current.rememberPassword ? current.savedPassword : ""));
        JCheckBox rememberBox = new JCheckBox("记住密码", current.rememberPassword);
        rememberBox.setOpaque(false);
        Runnable syncPassEnabled = () -> {
            boolean en = rememberBox.isSelected();
            passField.setEnabled(en);
            if (!en) passField.setText("");
        };
        rememberBox.addActionListener(e -> syncPassEnabled.run());
        syncPassEnabled.run();
        JComboBox<String> modeCombo = new JComboBox<>(new String[] {"被动模式", "主动模式"});
        modeCombo.setSelectedIndex(current.passiveMode ? 0 : 1);
        JCheckBox tlsBox = new JCheckBox("默认启用 FTPS", current.tlsEnabled);
        tlsBox.setOpaque(false);
        JCheckBox autoConnectBox = new JCheckBox("启动时自动连接上次的服务器", current.autoConnect);
        autoConnectBox.setOpaque(false);

        JPanel conn = page(pages, "默认连接");
        conn.add(formRow("服务器地址", hostField));
        conn.add(formRow("端口", portWrap));
        conn.add(formRow("默认用户名", userField));
        conn.add(formRow("默认密码", passField));
        conn.add(formRow("传输模式", modeCombo));
        JPanel connChecks = panel(new FlowLayout(FlowLayout.LEFT, px(16), 0), null);
        connChecks.add(rememberBox);
        connChecks.add(tlsBox);
        conn.add(connChecks);
        conn.add(autoConnectBox);

        JCheckBox logBox = new JCheckBox("启动时显示操作记录", current.showLog);
        logBox.setOpaque(false);
        JComboBox<String> layoutCombo = new JComboBox<>(new String[] {"详细信息", "紧凑列表"});
        layoutCombo.setSelectedIndex(current.compactList ? 1 : 0);

        JPanel view = page(pages, "界面偏好");
        view.add(formRow("默认列表布局", layoutCombo));
        view.add(logBox);

        JCheckBox officeExtBox = new JCheckBox("Office / PDF 默认使用系统程序打开", current.previewOfficeExternal);
        officeExtBox.setOpaque(false);
        JSpinner previewMaxSpin = spinner(current.previewMaxMb, 1, 200, 1);
        previewMaxSpin.setPreferredSize(new Dimension(px(110), px(25)));
        JPanel maxWrap = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        maxWrap.add(previewMaxSpin);
        JPanel preview = page(pages, "预览");
        preview.add(formRow("自动预览上限（MB）", maxWrap));
        preview.add(officeExtBox);

        JDialog dialog = new JDialog(owner, "客户端设置", Dialog.ModalityType.APPLICATION_MODAL);
        JPanel root = panel(new BorderLayout(), BAR);
        root.setBorder(new EmptyBorder(px(12), px(14), px(12), px(14)));
        root.add(pages, BorderLayout.CENTER);

        JButton okBtn = dialogButton("确定", () -> {
            String h = hostField.getText().trim();
            if (h.isEmpty()) {
                error(dialog, "请填写默认服务器地址。");
                return;
            }
            current.defaultHost = h;
            current.defaultPort = spinnerValue(portSpin);
            current.defaultUser = userField.getText().trim();
            current.passiveMode = modeCombo.getSelectedIndex() == 0;
            current.tlsEnabled = tlsBox.isSelected();
            current.autoConnect = autoConnectBox.isSelected();
            current.rememberPassword = rememberBox.isSelected();
            if (current.rememberPassword) {
                char[] pw = passField.getPassword();
                current.savedPassword = new String(pw);
                java.util.Arrays.fill(pw, '\0');
            } else {
                current.savedPassword = "";
                current.lastPassword = "";
            }
            current.showLog = logBox.isSelected();
            current.compactList = layoutCombo.getSelectedIndex() == 1;
            current.previewOfficeExternal = officeExtBox.isSelected();
            current.previewMaxMb = spinnerValue(previewMaxSpin);
            current.save();
            ClientPrefs.markInitialized();
            saved = true;
            dialog.dispose();
        });
        JButton cancelBtn = dialogButton("取消", dialog::dispose);

        JPanel footer = panel(new BorderLayout(), BAR);
        footer.setBorder(new EmptyBorder(px(12), 0, 0, 0));
        if (launchWizard != null) {
            footer.add(dialogButton("配置向导…", () -> {
                wizardRequested = true;
                dialog.dispose();
            }), BorderLayout.WEST);
        }
        JPanel actions = panel(new FlowLayout(FlowLayout.RIGHT, px(8), 0), BAR);
        actions.add(okBtn);
        actions.add(cancelBtn);
        footer.add(actions, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(okBtn);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        styleDialog(dialog, SETTINGS, 520, 430);
        dialog.setVisible(true);

        if (wizardRequested && launchWizard != null) {
            launchWizard.run();
            return false;
        }
        return saved;
    }
}
