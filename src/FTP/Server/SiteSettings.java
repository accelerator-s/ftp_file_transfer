package FTP.Server;

import FTP.Util.AppPaths;
import FTP.Util.SecurityUtil;
import FTP.Util.Util;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static FTP.Util.ShellIcon.*;
import static FTP.Util.WinUI.*;

/** 编辑站点配置，全部通过 Java Preferences 持久化，不依赖外部配置文件。 */
final class SiteSettings {
    static final class TlsOption {
        final String label;
        final String value;

        TlsOption(String label, String value) {
            this.label = label;
            this.value = value;
        }

        @Override public String toString() {
            return label;
        }
    }

    static final TlsOption[] TLS_OPTIONS = {
            new TlsOption("TLSv1.2 和 TLSv1.3（推荐）", ServerConfig.TLS_BOTH),
            new TlsOption("仅 TLSv1.3（更安全）", ServerConfig.TLS_13),
            new TlsOption("仅 TLSv1.2（兼容旧客户端）", ServerConfig.TLS_12)
    };

    static JComboBox<TlsOption> createTlsCombo(String currentValue) {
        JComboBox<TlsOption> combo = new JComboBox<>(TLS_OPTIONS);
        String normalized = ServerConfig.normalizeTlsProtocols(currentValue);
        for (TlsOption opt : TLS_OPTIONS) {
            if (opt.value.equals(normalized)) {
                combo.setSelectedItem(opt);
                break;
            }
        }
        return combo;
    }

    static JComboBox<String> createBindCombo(String currentValue) {
        JComboBox<String> combo = new JComboBox<>(ServerConfig.listLocalIpv4Addresses());
        combo.setEditable(true);
        if (currentValue != null && !currentValue.trim().isEmpty()) {
            combo.setSelectedItem(currentValue.trim());
        }
        return combo;
    }

    static String comboText(JComboBox<String> combo) {
        Object editorVal = combo.getEditor() != null ? combo.getEditor().getItem() : null;
        if (editorVal != null) return editorVal.toString().trim();
        Object sel = combo.getSelectedItem();
        return sel == null ? "" : sel.toString().trim();
    }

    static JPanel formRow(int labelWidth, String label, Component control, Component trailing) {
        JPanel line = panel(new BorderLayout(px(8), 0), null);
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(px(labelWidth), px(26)));
        line.add(l, BorderLayout.WEST);
        line.add(control, BorderLayout.CENTER);
        if (trailing != null) line.add(trailing, BorderLayout.EAST);
        return line;
    }

    static JPanel formRow(String label, Component control, Component trailing) {
        return formRow(148, label, control, trailing);
    }

    static JPanel browseRow(int labelWidth, String label, JTextField field, int mode, String desc, String... exts) {
        JButton browse = tool("浏览…", FOLDER, () -> {
            if (!field.isEnabled()) return;
            String cur = field.getText().trim();
            String memKey = "server." + label;
            JFileChooser picker = fileChooser(memKey, "server.last", cur);
            picker.setFileSelectionMode(mode);
            if (!cur.isEmpty()) {
                File f = new File(cur);
                if (f.exists() && f.getParentFile() != null
                        && f.getParentFile().equals(picker.getCurrentDirectory())) {
                    picker.setSelectedFile(f);
                }
            }
            if (mode == JFileChooser.FILES_ONLY && exts != null && exts.length > 0) {
                picker.setFileFilter(new FileNameExtensionFilter(desc, exts));
            }
            if (picker.showDialog(field, "选择") == JFileChooser.APPROVE_OPTION) {
                rememberChooserDir(memKey, "server.last", picker);
                field.setText(picker.getSelectedFile().getAbsolutePath());
            }
        });
        return formRow(labelWidth, label, field, browse);
    }

    static JPanel browseRow(String label, JTextField field, int mode, String desc, String... exts) {
        return browseRow(148, label, field, mode, desc, exts);
    }

    static JPanel withHint(Component control, String hintText) {
        if (control instanceof JSpinner) {
            control.setPreferredSize(new Dimension(px(116), px(25)));
        }
        JPanel p = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        p.add(control);
        if (hintText != null && !hintText.isEmpty()) {
            JLabel hint = new JLabel("  " + hintText);
            hint.setForeground(MUTED);
            p.add(hint);
        }
        return p;
    }

    static void ensureDir(String dirPath) throws IOException {
        File dir = new File(dirPath);
        if (!dir.exists()) {
            Files.createDirectories(dir.toPath());
        } else if (!dir.isDirectory()) {
            throw new IOException("共享路径不是有效文件夹：" + dirPath);
        }
    }

    private final ServerConfig current;
    private final Runnable launchWizard;
    private boolean saved;
    private boolean wizardRequested;

    SiteSettings(ServerConfig current, Runnable launchWizard) {
        this.current = current;
        this.launchWizard = launchWizard;
    }

    private static JPanel page(JTabbedPane pages, String title) {
        JPanel p = pad(panel(new GridLayout(0, 1, 0, px(7)), PAPER), 12, 16);
        JPanel holder = panel(new BorderLayout(), PAPER);
        holder.add(p, BorderLayout.NORTH);
        JScrollPane sc = scroll(holder);
        sc.getViewport().setBackground(PAPER);
        pages.addTab(title, sc);
        return p;
    }

    boolean edit(Window owner, int initialTab) {
        JTabbedPane pages = new JTabbedPane();

        // --- 基本设置 ---
        JComboBox<String> bindCombo = createBindCombo(current.getBindAddress());
        JSpinner portSpin = spinner(current.getControlPort(), 1, 65535, 1);
        JTextField rootField = field(new JTextField(current.getRootDirectory()));
        JComboBox<String> userSource = new JComboBox<>(new String[] {"SQLite 数据库", "文本文件"});
        JTextField dbField = field(new JTextField(current.getUsersDatabase().isEmpty()
                ? AppPaths.defaultUsersDatabase() : current.getUsersDatabase()));
        JTextField fileField = field(new JTextField(current.getUsersFile().isEmpty()
                ? AppPaths.defaultUsersFile() : current.getUsersFile()));
        JPanel dbRow = browseRow("用户数据库", dbField, JFileChooser.FILES_ONLY, "SQLite 数据库 (*.db)", "db", "sqlite");
        JPanel fileRow = browseRow("用户文件", fileField, JFileChooser.FILES_ONLY, "文本文件 (*.txt)", "txt");
        boolean useDb = !current.getUsersDatabase().trim().isEmpty();
        userSource.setSelectedIndex(useDb ? 0 : 1);
        Runnable syncUserSource = () -> {
            boolean sqlite = userSource.getSelectedIndex() == 0;
            setTreeEnabled(dbRow, sqlite);
            setTreeEnabled(fileRow, !sqlite);
        };
        userSource.addActionListener(e -> syncUserSource.run());
        syncUserSource.run();

        JPanel basic = pad(panel(new GridBagLayout(), PAPER), 12, 16);
        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        int rowIdx = 0;

        JLabel bindHint = new JLabel("127.0.0.1 仅本机，0.0.0.0 允许局域网访问");
        bindHint.setForeground(MUTED);
        bindHint.setBorder(new EmptyBorder(0, px(156), 0, 0));

        JLabel rootHint = new JLabel("目录不存在时，保存后自动创建");
        rootHint.setForeground(MUTED);
        rootHint.setBorder(new EmptyBorder(0, px(156), 0, 0));

        gc.gridy = rowIdx++;
        gc.insets = new Insets(0, 0, px(2), 0);
        basic.add(formRow("监听地址", bindCombo, null), gc);
        gc.gridy = rowIdx++;
        gc.insets = new Insets(0, 0, px(7), 0);
        basic.add(bindHint, gc);
        gc.gridy = rowIdx++;
        basic.add(formRow("控制端口", withHint(portSpin, "默认 2121"), null), gc);
        gc.gridy = rowIdx++;
        gc.insets = new Insets(0, 0, px(2), 0);
        basic.add(browseRow("共享目录", rootField, JFileChooser.DIRECTORIES_ONLY, null), gc);
        gc.gridy = rowIdx++;
        gc.insets = new Insets(0, 0, px(7), 0);
        basic.add(rootHint, gc);
        gc.gridy = rowIdx++;
        basic.add(formRow("用户来源", userSource, null), gc);
        gc.gridy = rowIdx++;
        basic.add(dbRow, gc);
        gc.gridy = rowIdx++;
        gc.insets = new Insets(0, 0, 0, 0);
        basic.add(fileRow, gc);

        JPanel basicHolder = panel(new BorderLayout(), PAPER);
        basicHolder.add(basic, BorderLayout.NORTH);
        JScrollPane basicScroll = scroll(basicHolder);
        basicScroll.getViewport().setBackground(PAPER);
        pages.addTab("基本设置", basicScroll);

        // --- 连接 ---
        JSpinner maxConnSpin = spinner(current.getMaxConnections(), 1, 10000, 1);
        JSpinner maxPerIpSpin = spinner(current.getMaxConnectionsPerIp(), 0, 10000, 1);
        int idleSec = current.getSessionTimeout() <= 0 ? 0 : (int) Math.min(86400, Math.round(current.getSessionTimeout() / 1000.0));
        JSpinner idleSecSpin = spinner(idleSec, 0, 86400, 10);
        JSpinner authSecSpin = spinner(current.getAuthTimeoutSeconds(), 0, 3600, 5);
        boolean hasPassiveRange = current.getPassivePortMin() > 0 && current.getPassivePortMax() >= current.getPassivePortMin();
        JCheckBox passiveRangeBox = new JCheckBox("指定被动端口范围", hasPassiveRange);
        passiveRangeBox.setOpaque(false);
        JSpinner passiveMinSpin = spinner(hasPassiveRange ? current.getPassivePortMin() : 51000, 1, 65535, 1);
        JSpinner passiveMaxSpin = spinner(hasPassiveRange ? current.getPassivePortMax() : 51020, 1, 65535, 1);
        passiveMinSpin.setPreferredSize(new Dimension(px(108), px(25)));
        passiveMaxSpin.setPreferredSize(new Dimension(px(108), px(25)));
        JPanel rangePanel = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        rangePanel.add(passiveMinSpin);
        rangePanel.add(new JLabel("  –  "));
        rangePanel.add(passiveMaxSpin);
        JPanel rangeRow = formRow("端口范围", rangePanel, null);
        Runnable syncPassive = () -> setTreeEnabled(rangeRow, passiveRangeBox.isSelected());
        passiveRangeBox.addActionListener(e -> syncPassive.run());
        syncPassive.run();

        JTextField publicIpField = field(new JTextField(current.getPassivePublicIp()));
        JCheckBox verboseBox = new JCheckBox("记录详细日志", current.isVerboseLogging());
        verboseBox.setOpaque(false);

        JPanel limits = page(pages, "连接");
        limits.add(formRow("最大连接数", withHint(maxConnSpin, null), null));
        limits.add(formRow("单 IP 最大连接数", withHint(maxPerIpSpin, "0 为不限"), null));
        limits.add(formRow("空闲超时", withHint(idleSecSpin, "秒（0 为不限）"), null));
        limits.add(formRow("未登录超时", withHint(authSecSpin, "秒（0 为不限）"), null));
        limits.add(passiveRangeBox);
        limits.add(rangeRow);
        limits.add(formRow("被动公网 IP", publicIpField, null));
        limits.add(verboseBox);
        JLabel netHint = new JLabel("未指定被动端口范围时由系统自动分配。");
        netHint.setForeground(MUTED);
        limits.add(netHint);

        // --- FTP SSL 设置 ---
        JCheckBox tlsEnabledBox = new JCheckBox("启用 FTPS", current.isTlsEnabled());
        JCheckBox tlsRequiredBox = new JCheckBox("仅允许加密连接（控制通道）", current.isTlsRequired());
        JCheckBox tlsDataBox = new JCheckBox("要求加密数据通道（PROT P）", current.isTlsDataRequired());
        for (JCheckBox b : new JCheckBox[] {tlsEnabledBox, tlsRequiredBox, tlsDataBox}) {
            b.setOpaque(false);
        }
        JComboBox<TlsOption> tlsCombo = createTlsCombo(current.getTlsProtocols());
        JTextField keystoreField = field(new JTextField(current.getTlsKeystorePath()));
        JPasswordField keystorePass = field(new JPasswordField(current.getTlsKeystorePassword()));
        JPanel tlsRow = formRow("TLS 协议版本", tlsCombo, null);
        JPanel keystoreRow = browseRow("密钥库文件", keystoreField, JFileChooser.FILES_ONLY,
                "密钥库文件 (*.p12, *.pfx, *.jks)", "p12", "pfx", "jks");
        JPanel keystorePassRow = formRow("密钥库密码", keystorePass, null);
        JLabel tlsHint = new JLabel("支持 .p12 / .pfx / .jks 格式证书密钥库。");
        tlsHint.setForeground(MUTED);
        Runnable syncTls = () -> {
            boolean en = tlsEnabledBox.isSelected();
            tlsRequiredBox.setEnabled(en);
            tlsDataBox.setEnabled(en);
            setTreeEnabled(tlsRow, en);
            setTreeEnabled(keystoreRow, en);
            setTreeEnabled(keystorePassRow, en);
            tlsHint.setEnabled(en);
            if (!en) tlsRequiredBox.setSelected(false);
        };
        tlsEnabledBox.addActionListener(e -> syncTls.run());
        syncTls.run();

        JPanel secure = page(pages, "FTP SSL 设置");
        secure.add(tlsEnabledBox);
        secure.add(tlsRequiredBox);
        secure.add(tlsDataBox);
        secure.add(tlsRow);
        secure.add(keystoreRow);
        secure.add(keystorePassRow);
        secure.add(tlsHint);

        // --- 安全防护 ---
        JCheckBox throttleBox = new JCheckBox("启用登录失败限流（按 IP 与账号）", current.isAuthThrottleEnabled());
        JSpinner maxAttemptsSpin = spinner(current.getAuthMaxAttempts(), 1, 1000, 1);
        JSpinner lockoutSpin = spinner(current.getAuthLockoutMinutes(), 0, 10080, 1);
        JPanel maxAttemptsRow = formRow("最大失败次数", withHint(maxAttemptsSpin, null), null);
        JPanel lockoutRow = formRow("锁定时长", withHint(lockoutSpin, "分钟"), null);
        Runnable syncThrottle = () -> {
            boolean en = throttleBox.isSelected();
            setTreeEnabled(maxAttemptsRow, en);
            setTreeEnabled(lockoutRow, en);
        };
        throttleBox.addActionListener(e -> syncThrottle.run());
        syncThrottle.run();

        JCheckBox passiveIpBox = new JCheckBox("启用被动模式数据 IP 校验", current.isPassiveIpCheck());
        JCheckBox activeBox = new JCheckBox("允许主动模式（PORT）", current.isActiveModeAllowed());
        JCheckBox symlinkBox = new JCheckBox("禁止访问符号链接", current.isSymlinkDeny());
        JCheckBox pwPolicyBox = new JCheckBox("启用密码强度策略", current.isPasswordPolicyEnabled());
        JSpinner maxUploadSpin = spinner(current.getMaxUploadMb(), 0, 102400, 10);
        JSpinner maxSpeedSpin = spinner(current.getMaxTransferKbps(), 0, 1048576, 64);

        JCheckBox ipFilterBox = new JCheckBox("启用 IP 黑白名单", current.isIpFilterEnabled());
        JTextField allowField = field(new JTextField(current.getIpAllowlist()));
        JTextField blockField = field(new JTextField(current.getIpBlocklist()));
        JPanel allowRow = formRow("IP 白名单", allowField, null);
        JPanel blockRow = formRow("IP 黑名单", blockField, null);
        JLabel ipHint = new JLabel("IP 列表支持逗号分隔的 IPv4/IPv6 地址或 CIDR 网段，留空表示不限制。");
        ipHint.setForeground(MUTED);
        Runnable syncIpFilter = () -> {
            boolean en = ipFilterBox.isSelected();
            setTreeEnabled(allowRow, en);
            setTreeEnabled(blockRow, en);
            ipHint.setEnabled(en);
        };
        ipFilterBox.addActionListener(e -> syncIpFilter.run());
        syncIpFilter.run();

        for (JCheckBox b : new JCheckBox[] {throttleBox, passiveIpBox, activeBox, symlinkBox, pwPolicyBox, ipFilterBox}) {
            b.setOpaque(false);
        }

        JPanel guard = page(pages, "安全防护");
        guard.add(throttleBox);
        guard.add(maxAttemptsRow);
        guard.add(lockoutRow);
        guard.add(passiveIpBox);
        guard.add(activeBox);
        guard.add(symlinkBox);
        guard.add(pwPolicyBox);
        guard.add(formRow("单文件上传上限", withHint(maxUploadSpin, "MB（0 为不限）"), null));
        guard.add(formRow("传输限速", withHint(maxSpeedSpin, "KB/s（0 为不限）"), null));
        guard.add(ipFilterBox);
        guard.add(allowRow);
        guard.add(blockRow);
        guard.add(ipHint);

        pages.setSelectedIndex(Math.max(0, Math.min(pages.getTabCount() - 1, initialTab)));

        JDialog dialog = new JDialog(owner, "FTP 站点设置", Dialog.ModalityType.APPLICATION_MODAL);
        JPanel root = panel(new BorderLayout(), BAR);
        root.setBorder(new EmptyBorder(px(12), px(14), px(12), px(14)));
        root.add(pages, BorderLayout.CENTER);

        JButton okBtn = dialogButton("确定", () -> {
            try {
                ServerConfig next = new ServerConfig();
                next.setBindAddress(comboText(bindCombo));
                next.setControlPort(spinnerValue(portSpin));
                String rootDir = rootField.getText().trim();
                if (rootDir.isEmpty()) throw new IOException("请填写或选择共享目录。");
                ensureDir(rootDir);
                next.setRootDirectory(rootDir);
                boolean useSqlite = userSource.getSelectedIndex() == 0;
                if (useSqlite) {
                    String db = dbField.getText().trim();
                    if (db.isEmpty()) throw new IOException("请填写或选择用户数据库路径。");
                    next.setUsersDatabase(db);
                    next.setUsersFile(fileField.getText().trim());
                } else {
                    String uf = fileField.getText().trim();
                    if (uf.isEmpty()) throw new IOException("请填写或选择用户文件路径。");
                    next.setUsersDatabase("");
                    next.setUsersFile(uf);
                }

                next.setMaxConnections(spinnerValue(maxConnSpin));
                next.setMaxConnectionsPerIp(spinnerValue(maxPerIpSpin));
                next.setSessionTimeout(spinnerValue(idleSecSpin) * 1000L);
                next.setAuthTimeoutSeconds(spinnerValue(authSecSpin));
                if (passiveRangeBox.isSelected()) {
                    next.setPassivePortRange(spinnerValue(passiveMinSpin), spinnerValue(passiveMaxSpin));
                } else {
                    next.setPassivePortRange(0, 0);
                }
                next.setPassivePublicIp(publicIpField.getText().trim());
                next.setVerboseLogging(verboseBox.isSelected());

                next.setTlsEnabled(tlsEnabledBox.isSelected());
                next.setTlsRequired(tlsEnabledBox.isSelected() && tlsRequiredBox.isSelected());
                next.setTlsDataRequired(tlsDataBox.isSelected());
                TlsOption selectedTls = (TlsOption) tlsCombo.getSelectedItem();
                next.setTlsProtocols(selectedTls == null ? ServerConfig.TLS_BOTH : selectedTls.value);
                next.setTlsKeystorePath(keystoreField.getText().trim());
                next.setTlsKeystorePassword(new String(keystorePass.getPassword()));

                next.setAuthThrottleEnabled(throttleBox.isSelected());
                next.setAuthMaxAttempts(spinnerValue(maxAttemptsSpin));
                next.setAuthLockoutMinutes(spinnerValue(lockoutSpin));
                next.setPassiveIpCheck(passiveIpBox.isSelected());
                next.setActiveModeAllowed(activeBox.isSelected());
                next.setSymlinkDeny(symlinkBox.isSelected());
                next.setPasswordPolicyEnabled(pwPolicyBox.isSelected());
                next.setMaxUploadMb(spinnerValue(maxUploadSpin));
                next.setMaxTransferKbps(spinnerValue(maxSpeedSpin));
                next.setIpFilterEnabled(ipFilterBox.isSelected());
                next.setIpAllowlist(allowField.getText().trim());
                next.setIpBlocklist(blockField.getText().trim());

                String allowErr = SecurityUtil.validateIpList(next.getIpAllowlist());
                if (allowErr != null) throw new IOException("IP 白名单有误，" + allowErr);
                String blockErr = SecurityUtil.validateIpList(next.getIpBlocklist());
                if (blockErr != null) throw new IOException("IP 黑名单有误，" + blockErr);

                next.saveToPreferences();
                ServerConfig.markInitialized();
                saved = true;
                dialog.dispose();
            } catch (Exception ex) {
                error(dialog, Util.describe(ex));
            }
        });
        JButton cancelBtn = dialogButton("取消", dialog::dispose);

        JPanel footer = panel(new BorderLayout(), BAR);
        footer.setBorder(new EmptyBorder(px(12), 0, 0, 0));
        if (launchWizard != null) {
            JButton wizardBtn = dialogButton("配置向导…", () -> {
                wizardRequested = true;
                dialog.dispose();
            });
            footer.add(wizardBtn, BorderLayout.WEST);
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
        styleDialog(dialog, SETTINGS, 600, 560);
        dialog.setVisible(true);

        if (wizardRequested && launchWizard != null) {
            launchWizard.run();
            return false;
        }
        return saved;
    }
}
