package FTP.Server;

import FTP.Util.FileLogger;
import FTP.Util.SecurityUtil;
import FTP.Util.Util;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static FTP.Util.ShellIcon.*;
import static FTP.Util.WinUI.*;

final class IpRulesDialog extends JDialog {
    private final JCheckBox allowEnabled = new JCheckBox("启用白名单");
    private final JCheckBox blockEnabled = new JCheckBox("启用黑名单");
    private final JTextArea allow = new JTextArea(), block = new JTextArea();

    IpRulesDialog(Window owner, ServerConfig config, Supplier<FtpServer> server, Consumer<String> status,
                  Set<String> selected, Boolean whitelist) {
        super(owner, "IP 黑白名单", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        Set<String> allowed = entries(config.getIpAllowlist()), denied = entries(config.getIpBlocklist());
        if (whitelist != null) {
            (whitelist ? denied : allowed).removeAll(selected);
            (whitelist ? allowed : denied).addAll(selected);
        }
        allow.setText(String.join("\n", allowed));
        block.setText(String.join("\n", denied));
        if (Boolean.TRUE.equals(whitelist)) {
            allowEnabled.setSelected(true);
            blockEnabled.setSelected(false);
        } else if (Boolean.FALSE.equals(whitelist)) {
            allowEnabled.setSelected(false);
            blockEnabled.setSelected(true);
        } else {
            allowEnabled.setSelected(config.isIpAllowlistEnabled());
            blockEnabled.setSelected(config.isIpBlocklistEnabled());
        }
        for (JCheckBox box : new JCheckBox[] {allowEnabled, blockEnabled}) {
            box.setOpaque(false);
            handCursor(box);
        }
        Runnable sync = () -> {
            boolean allowOn = allowEnabled.isSelected();
            boolean blockOn = blockEnabled.isSelected();
            allow.setEnabled(allowOn);
            allow.setBackground(allowOn ? PAPER : new Color(0xf0f0f0));
            allow.setCursor(Cursor.getPredefinedCursor(allowOn ? Cursor.TEXT_CURSOR : Cursor.DEFAULT_CURSOR));
            block.setEnabled(blockOn);
            block.setBackground(blockOn ? PAPER : new Color(0xf0f0f0));
            block.setCursor(Cursor.getPredefinedCursor(blockOn ? Cursor.TEXT_CURSOR : Cursor.DEFAULT_CURSOR));
        };
        allowEnabled.addActionListener(e -> {
            if (allowEnabled.isSelected()) blockEnabled.setSelected(false);
            sync.run();
        });
        blockEnabled.addActionListener(e -> {
            if (blockEnabled.isSelected()) allowEnabled.setSelected(false);
            sync.run();
        });
        sync.run();

        JPanel lists = panel(new GridLayout(1, 2, px(12), 0), PAPER);
        lists.add(editor(allowEnabled, "IP 或 CIDR，每行一个", allow));
        lists.add(editor(blockEnabled, "IP 或 CIDR，每行一个", block));
        JPanel content = panel(new BorderLayout(), PAPER);
        content.add(pad(lists, 14, 16));
        JPanel buttons = panel(new FlowLayout(FlowLayout.RIGHT, px(9), px(9)), BAR);
        buttons.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, RULE));
        JButton save = dialogButton("确定", () -> {
            try {
                Set<String> a = entries(allow.getText()), b = entries(block.getText());
                String white = String.join(",", a), black = String.join(",", b);
                String mode = allowEnabled.isSelected() ? ServerConfig.IP_FILTER_ALLOW
                        : blockEnabled.isSelected() ? ServerConfig.IP_FILTER_BLOCK : ServerConfig.IP_FILTER_NONE;
                ServerConfig.validateIpRules(mode, white, black);
                FtpServer current = server.get();
                if (!ServerConfig.IP_FILTER_NONE.equals(mode) && current != null) {
                    String activeAllow = ServerConfig.IP_FILTER_ALLOW.equals(mode) ? white : "";
                    String activeBlock = ServerConfig.IP_FILTER_BLOCK.equals(mode) ? black : "";
                    long affected = current.currentClients().stream().filter(c ->
                            !SecurityUtil.isIpAllowed(c.getClientAddress(), activeAllow, activeBlock)).count();
                    if (affected > 0 && !confirm(this, "应用 IP 名单", "新规则将断开 " + affected + " 个现有连接，确定应用吗？")) return;
                }
                config.saveIpRules(mode, white, black);
                int count = current == null ? 0 : current.enforceIpRules(config);
                String result = "已更新 IP 黑白名单" + (count > 0 ? "，断开 " + count + " 个连接。" : "。");
                status.accept(result);
                FileLogger.info(result);
                dispose();
            } catch (IOException ex) {
                error(this, Util.describe(ex));
            }
        });
        buttons.add(save);
        buttons.add(dialogButton("取消", this::dispose));
        content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content);
        getRootPane().setDefaultButton(save);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        styleDialog(this, LOCK, 590, 395);
    }

    static Set<String> entries(String raw) {
        Set<String> result = new LinkedHashSet<>();
        for (String part : raw.split("[,，\\r\\n]+")) {
            if (!part.trim().isEmpty()) result.add(part.trim());
        }
        return result;
    }

    private static JPanel editor(JCheckBox toggle, String sub, JTextArea text) {
        JPanel p = panel(new BorderLayout(0, px(6)), PAPER);
        JPanel head = panel(new BorderLayout(0, px(2)), PAPER);
        head.add(toggle, BorderLayout.NORTH);
        JLabel hint = new JLabel(sub);
        hint.setForeground(MUTED);
        head.add(hint, BorderLayout.SOUTH);
        p.add(head, BorderLayout.NORTH);
        text.setFont(FONT);
        text.setBorder(BorderFactory.createEmptyBorder(px(5), px(6), px(5), px(6)));
        JScrollPane pane = scroll(text);
        pane.setBorder(BorderFactory.createLineBorder(RULE));
        p.add(pane);
        return p;
    }
}
