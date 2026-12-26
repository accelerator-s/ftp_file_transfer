package FTP.Client;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

import static FTP.Util.ShellIcon.*;
import static FTP.Util.WinUI.*;

/** 客户端首次初始化及可重复唤起的紧凑向导窗口。 */
final class ClientSetupWizard {
    private static final String[] STEP_TITLES = {
            "默认服务器",
            "默认账号",
            "界面偏好"
    };

    private final ClientPrefs prefs;
    private final boolean firstRun;
    private int step;
    private boolean completed;

    ClientSetupWizard(ClientPrefs prefs, boolean firstRun) {
        this.prefs = prefs;
        this.firstRun = firstRun;
    }

    private static JPanel compactRow(String label, Component control) {
        JPanel line = panel(new BorderLayout(px(8), 0), null);
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(px(96), px(25)));
        line.add(l, BorderLayout.WEST);
        line.add(control, BorderLayout.CENTER);
        return line;
    }

    private static JPanel formContainer(Component... rows) {
        JPanel box = panel(new GridBagLayout(), PAPER);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, px(8), 0);
        for (int i = 0; i < rows.length; i++) {
            gc.gridy = i;
            box.add(rows[i], gc);
        }
        JPanel holder = panel(new BorderLayout(), PAPER);
        holder.setBorder(new EmptyBorder(px(14), px(18), px(8), px(18)));
        holder.add(box, BorderLayout.NORTH);
        return holder;
    }

    boolean run(Window owner) {
        JDialog dialog = new JDialog(owner, "FTP 客户端配置向导", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        // 1. 默认服务器
        JTextField hostField = field(new JTextField(prefs.defaultHost));
        JSpinner portSpin = spinner(prefs.defaultPort, 1, 65535, 1);
        portSpin.setPreferredSize(new Dimension(px(110), px(25)));
        JPanel portWrap = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        portWrap.add(portSpin);
        JComboBox<String> modeCombo = new JComboBox<>(new String[] {"被动模式", "主动模式"});
        modeCombo.setSelectedIndex(prefs.passiveMode ? 0 : 1);
        JCheckBox tlsBox = new JCheckBox("默认启用 FTPS", prefs.tlsEnabled);
        tlsBox.setOpaque(false);

        JPanel s1 = formContainer(
                compactRow("服务器地址", hostField),
                compactRow("端口", portWrap),
                compactRow("传输模式", modeCombo),
                tlsBox
        );

        // 2. 默认账号
        JTextField userField = field(new JTextField(prefs.defaultUser));
        JPasswordField passField = field(new JPasswordField(prefs.rememberPassword ? prefs.savedPassword : ""));
        JCheckBox rememberBox = new JCheckBox("记住密码", prefs.rememberPassword);
        rememberBox.setOpaque(false);
        Runnable syncPassEnabled = () -> {
            boolean en = rememberBox.isSelected();
            passField.setEnabled(en);
            if (!en) passField.setText("");
        };
        rememberBox.addActionListener(e -> syncPassEnabled.run());
        syncPassEnabled.run();
        JCheckBox autoConnectBox = new JCheckBox("启动时自动连接上次的服务器", prefs.autoConnect);
        autoConnectBox.setOpaque(false);
        JPanel s2 = formContainer(
                compactRow("默认用户名", userField),
                compactRow("默认密码", passField),
                rememberBox,
                autoConnectBox
        );

        // 3. 界面偏好
        JComboBox<String> layoutCombo = new JComboBox<>(new String[] {"详细信息", "紧凑列表"});
        layoutCombo.setSelectedIndex(prefs.compactList ? 1 : 0);
        JCheckBox logBox = new JCheckBox("启动时显示操作记录", prefs.showLog);
        logBox.setOpaque(false);
        JPanel s3 = formContainer(
                compactRow("列表布局", layoutCombo),
                logBox
        );

        // 左侧步骤栏
        JPanel rail = panel(new BorderLayout(), new Color(0xf0f4f9));
        rail.setPreferredSize(new Dimension(px(144), 0));
        rail.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, RULE));

        JPanel railHead = panel(new FlowLayout(FlowLayout.LEFT, px(8), px(14)), null);
        railHead.add(new JLabel(TRAY_CLIENT.icon(px(26))));
        JLabel appTitle = new JLabel(firstRun ? "初始配置" : "配置向导");
        appTitle.setFont(FONT.deriveFont(Font.BOLD, fontSize(14f)));
        appTitle.setForeground(new Color(0x163758));
        railHead.add(appTitle);
        rail.add(railHead, BorderLayout.NORTH);

        JLabel[] stepLabels = new JLabel[STEP_TITLES.length];
        JPanel stepList = panel(new GridLayout(0, 1, 0, px(2)), null);
        stepList.setBorder(new EmptyBorder(px(4), 0, 0, 0));
        for (int i = 0; i < STEP_TITLES.length; i++) {
            JLabel item = new JLabel((i + 1) + "  " + STEP_TITLES[i]);
            item.setOpaque(true);
            item.setBorder(new EmptyBorder(px(7), px(14), px(7), px(10)));
            stepLabels[i] = item;
            stepList.add(item);
        }
        JPanel listHolder = panel(new BorderLayout(), null);
        listHolder.add(stepList, BorderLayout.NORTH);
        rail.add(listHolder, BorderLayout.CENTER);

        // 右侧主区域
        JLabel contentTitle = new JLabel();
        contentTitle.setFont(FONT.deriveFont(Font.BOLD, fontSize(15f)));
        contentTitle.setForeground(new Color(0x163758));
        contentTitle.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, RULE),
                new EmptyBorder(px(13), px(18), px(10), px(18))));

        CardLayout cardsLayout = new CardLayout();
        JPanel cards = panel(cardsLayout, PAPER);
        cards.add(s1, "0");
        cards.add(s2, "1");
        cards.add(s3, "2");

        JPanel right = panel(new BorderLayout(), PAPER);
        right.add(contentTitle, BorderLayout.NORTH);
        right.add(cards, BorderLayout.CENTER);

        JButton prevBtn = dialogButton("上一步", () -> {});
        JButton nextBtn = dialogButton("下一步", () -> {});
        JButton leftBtn = dialogButton(firstRun ? "使用默认配置" : "取消", () -> {
            if (firstRun) {
                prefs.save();
                ClientPrefs.markInitialized();
                completed = true;
            }
            dialog.dispose();
        });

        Runnable refreshStep = () -> {
            cardsLayout.show(cards, Integer.toString(step));
            contentTitle.setText(STEP_TITLES[step]);
            for (int i = 0; i < stepLabels.length; i++) {
                JLabel l = stepLabels[i];
                if (i == step) {
                    l.setBackground(new Color(0xe1eefb));
                    l.setForeground(new Color(0x163758));
                    l.setFont(FONT.deriveFont(Font.BOLD));
                    l.setBorder(BorderFactory.createCompoundBorder(
                            BorderFactory.createMatteBorder(0, px(3), 0, 0, BLUE),
                            new EmptyBorder(px(7), px(11), px(7), px(10))));
                } else {
                    l.setBackground(new Color(0xf0f4f9));
                    l.setForeground(i < step ? TEXT_COLOR : MUTED);
                    l.setFont(FONT);
                    l.setBorder(new EmptyBorder(px(7), px(14), px(7), px(10)));
                }
            }
            prevBtn.setEnabled(step > 0);
            nextBtn.setText(step == STEP_TITLES.length - 1 ? "完成" : "下一步");
        };

        prevBtn.addActionListener(e -> {
            if (step > 0) {
                step--;
                refreshStep.run();
            }
        });

        nextBtn.addActionListener(e -> {
            if (step == 0) {
                if (hostField.getText().trim().isEmpty()) {
                    error(dialog, "请填写默认服务器地址。");
                    return;
                }
                spinnerValue(portSpin);
            }
            if (step < STEP_TITLES.length - 1) {
                step++;
                refreshStep.run();
                return;
            }
            prefs.defaultHost = hostField.getText().trim();
            prefs.defaultPort = spinnerValue(portSpin);
            prefs.defaultUser = userField.getText().trim();
            prefs.rememberPassword = rememberBox.isSelected();
            if (prefs.rememberPassword) {
                char[] pw = passField.getPassword();
                prefs.savedPassword = new String(pw);
                java.util.Arrays.fill(pw, '\0');
            } else {
                prefs.savedPassword = "";
                prefs.lastPassword = "";
            }
            prefs.autoConnect = autoConnectBox.isSelected();
            prefs.passiveMode = modeCombo.getSelectedIndex() == 0;
            prefs.tlsEnabled = tlsBox.isSelected();
            prefs.compactList = layoutCombo.getSelectedIndex() == 1;
            prefs.showLog = logBox.isSelected();
            prefs.save();
            ClientPrefs.markInitialized();
            completed = true;
            dialog.dispose();
        });

        JPanel footer = panel(new BorderLayout(), BAR);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, RULE),
                new EmptyBorder(px(9), px(14), px(9), px(14))));
        footer.add(leftBtn, BorderLayout.WEST);
        JPanel navBtns = panel(new FlowLayout(FlowLayout.RIGHT, px(8), 0), BAR);
        navBtns.add(prevBtn);
        navBtns.add(nextBtn);
        footer.add(navBtns, BorderLayout.EAST);

        JPanel body = panel(new BorderLayout(), PAPER);
        body.add(rail, BorderLayout.WEST);
        body.add(right, BorderLayout.CENTER);

        JPanel root = panel(new BorderLayout(), BAR);
        root.add(body, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(nextBtn);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        refreshStep.run();
        styleDialog(dialog, NETWORK, 510, 320);
        dialog.setVisible(true);
        return completed;
    }
}
