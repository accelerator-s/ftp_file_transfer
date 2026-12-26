package FTP.Server;

import FTP.Util.AppPaths;
import FTP.Util.SecurityUtil;
import FTP.Util.Util;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.IOException;
import java.util.function.Consumer;

import static FTP.Util.ShellIcon.*;
import static FTP.Util.WinUI.*;

/** 服务端首次初始化及可重复唤起的紧凑向导窗口。 */
final class ServerSetupWizard {
    private static final String[] STEP_TITLES = {
            "网络与监听",
            "目录与用户",
            "连接与传输",
            "安全加密",
            "安全防护",
            "窗口行为"
    };

    private final ServerConfig base;
    private final boolean firstRun;
    private final String currentCloseAction;
    private final boolean trayAvailable;
    private final Consumer<String> onCloseActionSaved;
    private int step;
    private boolean completed;

    ServerSetupWizard(ServerConfig base, boolean firstRun, String currentCloseAction,
                      boolean trayAvailable, Consumer<String> onCloseActionSaved) {
        this.base = base;
        this.firstRun = firstRun;
        this.currentCloseAction = currentCloseAction;
        this.trayAvailable = trayAvailable;
        this.onCloseActionSaved = onCloseActionSaved;
    }

    private static JPanel compactRow(String label, Component control, String suffix) {
        JPanel line = panel(new BorderLayout(px(8), 0), null);
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(px(108), px(25)));
        line.add(l, BorderLayout.WEST);
        if (suffix == null || suffix.isEmpty()) {
            line.add(control, BorderLayout.CENTER);
        } else {
            JPanel right = panel(new BorderLayout(px(6), 0), null);
            right.add(control, BorderLayout.CENTER);
            JLabel s = new JLabel(suffix);
            s.setForeground(MUTED);
            right.add(s, BorderLayout.EAST);
            line.add(right, BorderLayout.CENTER);
        }
        return line;
    }

    private static JPanel formContainer(Component... rows) {
        JPanel box = panel(new GridBagLayout(), PAPER);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, px(7), 0);
        for (int i = 0; i < rows.length; i++) {
            gc.gridy = i;
            box.add(rows[i], gc);
        }
        JPanel holder = panel(new BorderLayout(), PAPER);
        holder.setBorder(new EmptyBorder(px(14), px(18), px(8), px(18)));
        holder.add(box, BorderLayout.NORTH);
        JScrollPane sc = scroll(holder);
        sc.setBorder(BorderFactory.createEmptyBorder());
        sc.getViewport().setBackground(PAPER);
        JPanel wrap = panel(new BorderLayout(), PAPER);
        wrap.add(sc, BorderLayout.CENTER);
        return wrap;
    }

    private static JLabel note(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(MUTED);
        l.setFont(FONT.deriveFont(fontSize(12f)));
        return l;
    }

    private static JCheckBox check(String text, boolean selected) {
        JCheckBox b = new JCheckBox(text, selected);
        b.setOpaque(false);
        return b;
    }

    private static JSpinner sizedSpin(JSpinner sp, int width) {
        Dimension d = new Dimension(px(width), px(25));
        sp.setPreferredSize(d);
        sp.setMinimumSize(d);
        sp.setMaximumSize(d);
        return sp;
    }

    private static JPanel inlineWithNote(Component control, String suffix) {
        JPanel p = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        p.add(control);
        if (suffix != null && !suffix.isEmpty()) {
            JLabel s = new JLabel("  " + suffix);
            s.setForeground(MUTED);
            p.add(s);
        }
        return p;
    }

    boolean run(Window owner) {
        JDialog dialog = new JDialog(owner, "FTP 服务端配置向导", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        // 1. 网络与监听
        JComboBox<String> bindCombo = SiteSettings.createBindCombo(base.getBindAddress());
        bindCombo.setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
        JSpinner portSpin = spinner(base.getControlPort(), 1, 65535, 1);
        portSpin.setPreferredSize(new Dimension(px(120), px(25)));
        JPanel portWrap = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        portWrap.add(portSpin);
        JLabel portDefault = note("  默认 2121");
        portWrap.add(portDefault);
        JLabel bindNote = note("127.0.0.1 仅本机，0.0.0.0 允许局域网访问");
        bindNote.setBorder(new EmptyBorder(0, px(116), px(4), 0));
        JLabel portNote = note("Linux/macOS 使用 21 端口需管理员权限");
        portNote.setBorder(new EmptyBorder(0, px(116), 0, 0));
        JPanel s1 = formContainer(
                compactRow("监听地址", bindCombo, null),
                bindNote,
                compactRow("控制端口", portWrap, null),
                portNote
        );

        // 2. 目录与用户
        JTextField rootField = field(new JTextField(base.getRootDirectory().isEmpty()
                ? AppPaths.defaultRootDirectory() : base.getRootDirectory()));
        JComboBox<String> userSource = new JComboBox<>(new String[] {"SQLite 数据库", "文本文件"});
        JTextField dbField = field(new JTextField(base.getUsersDatabase().isEmpty()
                ? AppPaths.defaultUsersDatabase() : base.getUsersDatabase()));
        JTextField fileField = field(new JTextField(base.getUsersFile().isEmpty()
                ? AppPaths.defaultUsersFile() : base.getUsersFile()));
        JPanel dbRow = SiteSettings.browseRow(108, "用户数据库", dbField, JFileChooser.FILES_ONLY, "SQLite 数据库 (*.db)", "db", "sqlite");
        JPanel fileRow = SiteSettings.browseRow(108, "用户文件", fileField, JFileChooser.FILES_ONLY, "文本文件 (*.txt)", "txt");
        userSource.setSelectedIndex(!base.getUsersDatabase().isEmpty() ? 0 : 1);
        Runnable syncUser = () -> {
            boolean sqlite = userSource.getSelectedIndex() == 0;
            setTreeEnabled(dbRow, sqlite);
            setTreeEnabled(fileRow, !sqlite);
        };
        userSource.addActionListener(e -> syncUser.run());
        syncUser.run();

        JPanel s2 = formContainer(
                SiteSettings.browseRow(108, "共享目录", rootField, JFileChooser.DIRECTORIES_ONLY, null),
                compactRow("用户来源", userSource, null),
                dbRow,
                fileRow,
                note("目录不存在时将在完成配置后自动创建")
        );

        // 3. 连接与传输
        JSpinner maxConnSpin = sizedSpin(spinner(base.getMaxConnections(), 1, 10000, 1), 106);
        JSpinner maxPerIpSpin = sizedSpin(spinner(base.getMaxConnectionsPerIp(), 0, 10000, 1), 106);
        int idleSec = base.getSessionTimeout() <= 0 ? 0 : (int) Math.min(86400, Math.round(base.getSessionTimeout() / 1000.0));
        JSpinner idleSecSpin = sizedSpin(spinner(idleSec, 0, 86400, 10), 106);
        JSpinner authSecSpin = sizedSpin(spinner(base.getAuthTimeoutSeconds(), 0, 3600, 5), 106);
        boolean hasRange = base.getPassivePortMin() > 0 && base.getPassivePortMax() >= base.getPassivePortMin();
        JCheckBox passiveRangeBox = check("指定被动端口范围", hasRange);
        JSpinner pMinSpin = sizedSpin(spinner(hasRange ? base.getPassivePortMin() : 51000, 1, 65535, 1), 98);
        JSpinner pMaxSpin = sizedSpin(spinner(hasRange ? base.getPassivePortMax() : 51020, 1, 65535, 1), 98);
        JPanel rangePanel = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        rangePanel.add(pMinSpin);
        rangePanel.add(new JLabel("  –  "));
        rangePanel.add(pMaxSpin);
        JPanel rangeRow = compactRow("端口范围", rangePanel, null);
        Runnable syncPassive = () -> setTreeEnabled(rangeRow, passiveRangeBox.isSelected());
        passiveRangeBox.addActionListener(e -> syncPassive.run());
        syncPassive.run();
        JTextField publicIpField = field(new JTextField(base.getPassivePublicIp()));
        publicIpField.setPreferredSize(new Dimension(px(190), px(25)));
        JCheckBox verboseBox = check("记录详细日志", base.isVerboseLogging());

        JPanel s3 = formContainer(
                compactRow("最大连接数", inlineWithNote(maxConnSpin, null), null),
                compactRow("单 IP 上限", inlineWithNote(maxPerIpSpin, "0 为不限"), null),
                compactRow("空闲超时", inlineWithNote(idleSecSpin, "秒（0 为不限）"), null),
                compactRow("未登录超时", inlineWithNote(authSecSpin, "秒（0 为不限）"), null),
                passiveRangeBox,
                rangeRow,
                compactRow("被动公网 IP", inlineWithNote(publicIpField, "可留空"), null),
                verboseBox
        );

        // 4. 安全加密
        JCheckBox tlsEnabledBox = check("启用 FTPS", base.isTlsEnabled());
        JCheckBox tlsRequiredBox = check("仅允许加密连接（控制通道）", base.isTlsRequired());
        JCheckBox tlsDataBox = check("要求加密数据通道（PROT P）", base.isTlsDataRequired());
        JComboBox<SiteSettings.TlsOption> tlsCombo = SiteSettings.createTlsCombo(base.getTlsProtocols());
        JTextField ksField = field(new JTextField(base.getTlsKeystorePath()));
        JPasswordField ksPass = field(new JPasswordField(base.getTlsKeystorePassword()));
        JPanel tlsRow = compactRow("TLS 版本", tlsCombo, null);
        JPanel ksRow = SiteSettings.browseRow(108, "密钥库文件", ksField, JFileChooser.FILES_ONLY,
                "密钥库文件 (*.p12, *.pfx, *.jks)", "p12", "pfx", "jks");
        JPanel ksPassRow = compactRow("密钥库密码", ksPass, null);
        JLabel tlsNote = note("支持 .p12 / .pfx / .jks 格式");
        Runnable syncTls = () -> {
            boolean en = tlsEnabledBox.isSelected();
            tlsRequiredBox.setEnabled(en);
            tlsDataBox.setEnabled(en);
            setTreeEnabled(tlsRow, en);
            setTreeEnabled(ksRow, en);
            setTreeEnabled(ksPassRow, en);
            tlsNote.setEnabled(en);
            if (!en) tlsRequiredBox.setSelected(false);
        };
        tlsEnabledBox.addActionListener(e -> syncTls.run());
        syncTls.run();

        JPanel s4 = formContainer(
                tlsEnabledBox,
                tlsRequiredBox,
                tlsDataBox,
                tlsRow,
                ksRow,
                ksPassRow,
                tlsNote
        );

        // 5. 安全防护
        JCheckBox throttleBox = check("登录失败限流", base.isAuthThrottleEnabled());
        JSpinner maxAttemptsSpin = sizedSpin(spinner(base.getAuthMaxAttempts(), 1, 1000, 1), 72);
        JSpinner lockoutSpin = sizedSpin(spinner(base.getAuthLockoutMinutes(), 0, 10080, 1), 72);
        JLabel throttleL1 = new JLabel("失败");
        JLabel throttleL2 = new JLabel("次后锁");
        JLabel throttleL3 = new JLabel("分钟");
        Runnable syncThrottle = () -> {
            boolean en = throttleBox.isSelected();
            throttleL1.setEnabled(en);
            throttleL2.setEnabled(en);
            throttleL3.setEnabled(en);
            maxAttemptsSpin.setEnabled(en);
            lockoutSpin.setEnabled(en);
        };
        throttleBox.addActionListener(e -> syncThrottle.run());
        syncThrottle.run();
        JPanel throttleRow = panel(new FlowLayout(FlowLayout.LEFT, px(5), 0), null);
        throttleRow.add(throttleBox);
        throttleRow.add(throttleL1);
        throttleRow.add(maxAttemptsSpin);
        throttleRow.add(throttleL2);
        throttleRow.add(lockoutSpin);
        throttleRow.add(throttleL3);

        JCheckBox passiveIpBox = check("被动数据 IP 校验", base.isPassiveIpCheck());
        JCheckBox activeBox = check("允许主动模式（PORT）", base.isActiveModeAllowed());
        JCheckBox symlinkBox = check("禁止访问符号链接", base.isSymlinkDeny());
        JCheckBox pwPolicyBox = check("启用密码强度策略", base.isPasswordPolicyEnabled());
        JPanel checks = panel(new GridLayout(2, 2, px(10), px(4)), null);
        checks.add(passiveIpBox);
        checks.add(activeBox);
        checks.add(symlinkBox);
        checks.add(pwPolicyBox);

        JSpinner maxUploadSpin = sizedSpin(spinner(base.getMaxUploadMb(), 0, 102400, 10), 106);
        JSpinner maxSpeedSpin = sizedSpin(spinner(base.getMaxTransferKbps(), 0, 1048576, 64), 106);

        JPanel s5 = formContainer(
                throttleRow,
                checks,
                compactRow("上传上限", inlineWithNote(maxUploadSpin, "MB（0 为不限）"), null),
                compactRow("传输限速", inlineWithNote(maxSpeedSpin, "KB/s（0 为不限）"), null)
        );

        // 6. 窗口行为
        JRadioButton askOpt = new JRadioButton("每次关闭窗口时询问");
        JRadioButton trayOpt = new JRadioButton("最小化到系统托盘");
        JRadioButton exitOpt = new JRadioButton("直接退出程序");
        for (JRadioButton r : new JRadioButton[] {askOpt, trayOpt, exitOpt}) r.setOpaque(false);
        ButtonGroup closeGroup = new ButtonGroup();
        closeGroup.add(askOpt);
        closeGroup.add(trayOpt);
        closeGroup.add(exitOpt);
        if (trayAvailable && "tray".equals(currentCloseAction)) trayOpt.setSelected(true);
        else if ("exit".equals(currentCloseAction)) exitOpt.setSelected(true);
        else askOpt.setSelected(true);
        if (!trayAvailable) trayOpt.setEnabled(false);

        JLabel trayStatus = note(trayAvailable ? "系统托盘可用" : "当前桌面环境不支持系统托盘");
        trayStatus.setForeground(trayAvailable ? new Color(0x137335) : ERROR);
        JPanel s6 = formContainer(
                new JLabel("关闭主窗口时："),
                askOpt,
                trayOpt,
                exitOpt,
                trayStatus
        );

        // 左侧步骤栏
        JPanel rail = panel(new BorderLayout(), new Color(0xf0f4f9));
        rail.setPreferredSize(new Dimension(px(152), 0));
        rail.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, RULE));

        JPanel railHead = panel(new FlowLayout(FlowLayout.LEFT, px(8), px(14)), null);
        railHead.add(new JLabel(TRAY_SERVER_STOPPED.icon(px(26))));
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
        cards.add(s4, "3");
        cards.add(s5, "4");
        cards.add(s6, "5");

        JPanel right = panel(new BorderLayout(), PAPER);
        right.add(contentTitle, BorderLayout.NORTH);
        right.add(cards, BorderLayout.CENTER);

        // 底部按钮栏
        JButton prevBtn = dialogButton("上一步", () -> {});
        JButton nextBtn = dialogButton("下一步", () -> {});
        JButton leftBtn = dialogButton(firstRun ? "使用默认配置" : "取消", () -> {
            if (firstRun) {
                try {
                    SiteSettings.ensureDir(base.getRootDirectory());
                    base.saveToPreferences();
                    ServerConfig.markInitialized();
                    completed = true;
                } catch (Exception ex) {
                    error(dialog, Util.describe(ex));
                    return;
                }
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
            try {
                if (step == 0) {
                    String bind = SiteSettings.comboText(bindCombo);
                    if (!SecurityUtil.isLiteralIp(bind)) throw new IOException("监听地址必须是有效的 IPv4 或 IPv6 地址。");
                    spinnerValue(portSpin);
                } else if (step == 1) {
                    if (rootField.getText().trim().isEmpty()) throw new IOException("请填写或选择共享目录。");
                    if (userSource.getSelectedIndex() == 0 && dbField.getText().trim().isEmpty())
                        throw new IOException("请填写或选择用户数据库路径。");
                    if (userSource.getSelectedIndex() == 1 && fileField.getText().trim().isEmpty())
                        throw new IOException("请填写或选择用户文件路径。");
                } else if (step == 2) {
                    if (passiveRangeBox.isSelected() && spinnerValue(pMinSpin) > spinnerValue(pMaxSpin))
                        throw new IOException("起始端口不能大于结束端口。");
                    String pubIp = publicIpField.getText().trim();
                    if (!pubIp.isEmpty() && !SecurityUtil.isValidIpv4(pubIp))
                        throw new IOException("被动公网 IP 必须是有效的 IPv4 地址。");
                } else if (step == 3) {
                    if (tlsEnabledBox.isSelected() && ksField.getText().trim().isEmpty())
                        throw new IOException("启用 FTPS 时请选择密钥库文件。");
                }

                if (step < STEP_TITLES.length - 1) {
                    step++;
                    refreshStep.run();
                    return;
                }

                ServerConfig next = new ServerConfig();
                next.setBindAddress(SiteSettings.comboText(bindCombo));
                next.setControlPort(spinnerValue(portSpin));
                String rootDir = rootField.getText().trim();
                SiteSettings.ensureDir(rootDir);
                next.setRootDirectory(rootDir);
                if (userSource.getSelectedIndex() == 0) {
                    next.setUsersDatabase(dbField.getText().trim());
                    next.setUsersFile(fileField.getText().trim());
                } else {
                    next.setUsersDatabase("");
                    next.setUsersFile(fileField.getText().trim());
                }
                next.setMaxConnections(spinnerValue(maxConnSpin));
                next.setMaxConnectionsPerIp(spinnerValue(maxPerIpSpin));
                next.setSessionTimeout(spinnerValue(idleSecSpin) * 1000L);
                next.setAuthTimeoutSeconds(spinnerValue(authSecSpin));
                if (passiveRangeBox.isSelected()) {
                    next.setPassivePortRange(spinnerValue(pMinSpin), spinnerValue(pMaxSpin));
                } else {
                    next.setPassivePortRange(0, 0);
                }
                next.setPassivePublicIp(publicIpField.getText().trim());
                next.setVerboseLogging(verboseBox.isSelected());

                next.setTlsEnabled(tlsEnabledBox.isSelected());
                next.setTlsRequired(tlsEnabledBox.isSelected() && tlsRequiredBox.isSelected());
                next.setTlsDataRequired(tlsDataBox.isSelected());
                SiteSettings.TlsOption opt = (SiteSettings.TlsOption) tlsCombo.getSelectedItem();
                next.setTlsProtocols(opt == null ? ServerConfig.TLS_BOTH : opt.value);
                next.setTlsKeystorePath(ksField.getText().trim());
                next.setTlsKeystorePassword(new String(ksPass.getPassword()));

                next.setAuthThrottleEnabled(throttleBox.isSelected());
                next.setAuthMaxAttempts(spinnerValue(maxAttemptsSpin));
                next.setAuthLockoutMinutes(spinnerValue(lockoutSpin));
                next.setPassiveIpCheck(passiveIpBox.isSelected());
                next.setActiveModeAllowed(activeBox.isSelected());
                next.setSymlinkDeny(symlinkBox.isSelected());
                next.setPasswordPolicyEnabled(pwPolicyBox.isSelected());
                next.setMaxUploadMb(spinnerValue(maxUploadSpin));
                next.setMaxTransferKbps(spinnerValue(maxSpeedSpin));
                next.setIpFilterEnabled(base.isIpFilterEnabled());
                next.setIpAllowlist(base.getIpAllowlist());
                next.setIpBlocklist(base.getIpBlocklist());

                next.saveToPreferences();
                ServerConfig.markInitialized();
                if (onCloseActionSaved != null) {
                    if (trayOpt.isSelected() && trayAvailable) onCloseActionSaved.accept("tray");
                    else if (exitOpt.isSelected()) onCloseActionSaved.accept("exit");
                    else onCloseActionSaved.accept("ask");
                }
                completed = true;
                dialog.dispose();
            } catch (Exception ex) {
                error(dialog, Util.describe(ex));
            }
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
        styleDialog(dialog, SERVER, 600, 425);
        dialog.setVisible(true);
        return completed;
    }
}
