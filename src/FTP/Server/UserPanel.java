package FTP.Server;

import FTP.Util.Util;
import org.mindrot.jbcrypt.BCrypt;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.sql.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import static FTP.Util.WinUI.*;
import static FTP.Util.ShellIcon.*;

/** 管理站点配置的 SQLite 用户库，数据库路径仅在站点设置中配置。 */
final class UserPanel extends JPanel {
    private static final String TABLE = SqliteUserStore.TABLE;
    private final DefaultTableModel tableModel = model("用户名", "角色", "状态", "创建时间");
    private final JTable userTable = table(tableModel, 175, 105, 110, 170);
    private final JLabel emptyHint = new JLabel("<html><div style='text-align:center'>当前站点使用文本文件存储账号。<br>如需在界面中管理用户，请在“基本设置”中将用户来源切换为 SQLite 数据库。</div></html>", SwingConstants.CENTER);
    private final JPanel body = panel(new CardLayout(), PAPER);
    final JButton add = button("添加用户…", ADD_USER, 17, () -> edit(false));
    final JButton change = button("编辑用户…", RENAME, 17, () -> edit(true));
    final JButton toggle = button("停用用户", STOP, 17, this::toggleEnabled);
    final JButton remove = button("删除用户", DELETE, 17, this::deleteUser);
    private final Consumer<String> status;
    private final BooleanSupplier passwordPolicy;
    private String currentDbPath;

    UserPanel(Consumer<String> status, BooleanSupplier passwordPolicy) {
        super(new BorderLayout());
        this.status = status;
        this.passwordPolicy = passwordPolicy;
        setBackground(PAPER);
        emptyHint.setForeground(MUTED);
        body.add(scroll(userTable), "LIST");
        body.add(pad(emptyHint, 24, 24), "EMPTY");
        add(body, BorderLayout.CENTER);
        JLabel hint = pad(new JLabel("权限说明：只读（浏览、下载）  读写（另可上传、删除文件）  管理员（全部权限，含目录管理）"), 5, 10);
        hint.setForeground(MUTED);
        hint.setBackground(BAR);
        hint.setOpaque(true);
        hint.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, RULE),
                new javax.swing.border.EmptyBorder(px(5), px(10), px(5), px(10))));
        add(hint, BorderLayout.SOUTH);
        userTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        userTable.setAutoCreateRowSorter(true);
        userTable.setDefaultRenderer(Object.class, new Cells() {
            final Icon icon = USER.icon(px(17));
            public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(t, v, s, f, r, c);
                setIcon(c == 0 ? icon : null);
                if (c == 2 && "已启用".equals(v)) setForeground(new Color(0x137335));
                return this;
            }
        });
        userTable.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "DELETE_USER");
        userTable.getActionMap().put("DELETE_USER", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                if (remove.isEnabled()) remove.doClick();
            }
        });
        userTable.addMouseListener(new MouseAdapter() {
            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                JPopupMenu menu = new JPopupMenu();
                boolean canEdit = currentDbPath != null;
                boolean hasRow = userTable.getSelectedRow() >= 0;
                menu.add(item("添加用户…", ADD_USER, () -> SwingUtilities.invokeLater(() -> edit(false)))).setEnabled(canEdit);
                menu.addSeparator();
                menu.add(item("编辑用户…", RENAME, () -> SwingUtilities.invokeLater(() -> edit(true)))).setEnabled(hasRow);
                boolean en = hasRow && "已启用".equals(userTable.getValueAt(userTable.getSelectedRow(), 2));
                menu.add(item(en ? "停用用户" : "启用用户", en ? STOP : START, () -> SwingUtilities.invokeLater(UserPanel.this::toggleEnabled))).setEnabled(hasRow);
                menu.add(item("删除用户", DELETE, () -> SwingUtilities.invokeLater(UserPanel.this::deleteUser))).setEnabled(hasRow);
                menu.show(userTable, e.getX(), e.getY());
            }
            @Override public void mousePressed(MouseEvent e) {
                int r = userTable.rowAtPoint(e.getPoint());
                if (r < 0) userTable.clearSelection();
                else if (SwingUtilities.isRightMouseButton(e)) userTable.setRowSelectionInterval(r, r);
                popup(e);
            }
            @Override public void mouseReleased(MouseEvent e) {
                popup(e);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && userTable.rowAtPoint(e.getPoint()) >= 0)
                    edit(true);
            }
        });
        userTable.getSelectionModel().addListSelectionListener(e -> update());
        update();
    }

    int count() {
        return tableModel.getRowCount();
    }

    boolean isBound() {
        return currentDbPath != null;
    }

    private Component dialogOwner() {
        Window w = SwingUtilities.getWindowAncestor(this);
        return w != null ? w : this;
    }

    private void update() {
        int r = userTable.getSelectedRow();
        add.setEnabled(currentDbPath != null);
        change.setEnabled(r >= 0);
        toggle.setEnabled(r >= 0);
        remove.setEnabled(r >= 0);
        boolean enabled = r >= 0 && "已启用".equals(userTable.getValueAt(r, 2));
        toggle.setText(enabled ? "停用用户" : "启用用户");
        toggle.setIcon((enabled ? STOP : START).icon(px(17)));
        ((CardLayout) body.getLayout()).show(body, currentDbPath == null ? "EMPTY" : "LIST");
    }

    private static String describeRole(UserProfile profile) {
        if (profile == null) return "";
        switch (profile) {
            case BASICO:
                return "可浏览目录、查看文件信息和下载文件";
            case INTERMEDIO:
                return "包含只读权限，另可上传和删除文件";
            case ADMINISTRADOR:
                return "包含读写权限，另可新建、删除和重命名目录";
            default:
                return "";
        }
    }

    boolean bind(String path) {
        String target = path == null ? "" : path.trim();
        if (target.isEmpty()) {
            currentDbPath = null;
            tableModel.setRowCount(0);
            update();
            return true;
        }
        try {
            File parent = new File(target).getAbsoluteFile().getParentFile();
            if (parent != null) java.nio.file.Files.createDirectories(parent.toPath());
            new SqliteUserStore(target).initSchema();
            currentDbPath = target;
            reload();
            return true;
        } catch (Exception ex) {
            currentDbPath = null;
            tableModel.setRowCount(0);
            update();
            error(dialogOwner(), Util.describe(ex));
            return false;
        }
    }

    private Connection connection() throws SQLException {
        Connection conn = DriverManager.getConnection("jdbc:sqlite:" + new File(currentDbPath).getAbsolutePath());
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA busy_timeout=5000");
        }
        return conn;
    }

    void reload() {
        tableModel.setRowCount(0);
        if (currentDbPath == null) {
            status.accept("当前站点使用文本文件存储账号，可在“基本设置”中切换用户来源。");
            update();
            return;
        }
        java.util.List<Object[]> rows = new java.util.ArrayList<>();
        try(Connection conn = connection(); Statement st = conn.createStatement();
                    ResultSet rs = st.executeQuery("SELECT username,profile,enabled,created_at FROM " + TABLE + " ORDER BY username")) {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm");
            while (rs.next()) {
                String date = rs.getString(4);
                try {
                    date = fmt.format(new Date(Long.parseLong(date)));
                } catch (NumberFormatException ignored) {}
                rows.add(new Object[] {rs.getString(1), UserProfile.valueOf(rs.getString(2)),
                                       rs.getInt(3) != 0 ? "已启用" : "已停用", date
                                      });
            }
            userTable.clearSelection();
            replaceRows(tableModel, rows);
            status.accept("共 " + count() + " 个用户");
        } catch (Exception ex) {
            userTable.clearSelection();
            replaceRows(tableModel, java.util.Collections.emptyList());
            error(dialogOwner(), Util.describe(ex));
        }
        update();
    }

    private void edit(boolean existing) {
        if (currentDbPath == null) {
            error(dialogOwner(), "当前未绑定 SQLite 用户数据库，请在“基本设置”中切换用户来源。");
            return;
        }
        int row = userTable.getSelectedRow();
        if (existing && row < 0) return;
        String originalName = existing ? userTable.getValueAt(row, 0).toString() : null;
        JTextField name = field(new JTextField(24));
        JPasswordField password = field(new JPasswordField());
        JComboBox<UserProfile> role = new JComboBox<>(UserProfile.values());
        handCursor(role);
        JLabel roleDesc = new JLabel();
        roleDesc.setForeground(MUTED);
        if (existing) {
            name.setText(originalName);
            role.setSelectedItem(userTable.getValueAt(row, 1));
        }
        roleDesc.setText(describeRole((UserProfile) role.getSelectedItem()));
        role.addActionListener(e -> roleDesc.setText(describeRole((UserProfile) role.getSelectedItem())));
        JPanel form = stack(new JLabel("用户名"), name,
                            new JLabel(existing ? "新密码（留空则不修改）" : "密码"),
                            password, new JLabel("角色与权限"), role, roleDesc);
        Component owner = dialogOwner();
        while (JOptionPane.showConfirmDialog(owner, form, existing ? "编辑用户" : "添加用户",
                                             JOptionPane.OK_CANCEL_OPTION,
                                             JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            char[] passChars = password.getPassword();
            String id = name.getText().trim(), pass = new String(passChars);
            java.util.Arrays.fill(passChars, '\0');
            if ((!existing || !id.equals(originalName)) && !FTP.Util.SecurityUtil.isValidUsername(id)) {
                error(owner, "用户名无效（1 到 64 个字符，不能包含英文冒号或控制字符）。");
                continue;
            }
            if (!existing && pass.isEmpty()) {
                error(owner, "请输入密码。");
                continue;
            }
            if (!pass.isEmpty() && passwordPolicy.getAsBoolean()) {
                String pwErr = FTP.Util.SecurityUtil.validatePassword(id, pass);
                if (pwErr != null) {
                    error(owner, pwErr);
                    continue;
                }
            }
            String sql = !existing ? "INSERT INTO " + TABLE + " (profile,username,password_hash,created_at) VALUES (?,?,?,?)" :
                         "UPDATE " + TABLE + " SET profile=?,username=?" + (pass.isEmpty() ? "" : ",password_hash=?") + " WHERE username=?";
            try (Connection c = connection(); PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, ((UserProfile) role.getSelectedItem()).name());
                ps.setString(2, id);
                int i = 3;
                if (!pass.isEmpty()) ps.setString(i++, BCrypt.hashpw(pass, BCrypt.gensalt(12)));
                ps.setString(i, existing ? originalName : Long.toString(System.currentTimeMillis()));
                int updated = ps.executeUpdate();
                if (existing && updated == 0) {
                    error(owner, "未找到原用户“" + originalName + "”，可能已被修改或删除，请刷新列表后重试。");
                    reload();
                    return;
                }
            } catch (Exception ex) {
                String msg = ex.getMessage();
                if (msg != null && msg.toUpperCase().contains("UNIQUE")) {
                    error(owner, "用户名“" + id + "”已存在，请换一个名称。");
                } else {
                    error(owner, Util.describe(ex));
                }
                continue;
            }
            reload();
            String msg = !existing ? "已添加用户“" + id + "”，立即生效。"
                    : !id.equals(originalName) ? "已将用户“" + originalName + "”重命名为“" + id + "”，立即生效。"
                    : "已更新用户“" + id + "”，立即生效。";
            status.accept(msg);
            return;
        }
    }

    private void toggleEnabled() {
        int row = userTable.getSelectedRow();
        if (row < 0 || currentDbPath == null) return;
        String name = userTable.getValueAt(row, 0).toString();
        boolean enabled = "已启用".equals(userTable.getValueAt(row, 2));
        try (Connection c = connection();
             PreparedStatement ps = c.prepareStatement("UPDATE " + TABLE + " SET enabled=? WHERE username=?")) {
            ps.setInt(1, enabled ? 0 : 1);
            ps.setString(2, name);
            ps.executeUpdate();
        } catch (Exception ex) {
            error(dialogOwner(), Util.describe(ex));
            return;
        }
        reload();
        status.accept("用户“" + name + "”" + (enabled ? "已停用。" : "已启用。"));
    }

    private void deleteUser() {
        int row = userTable.getSelectedRow();
        if (row < 0 || currentDbPath == null) return;
        String name = userTable.getValueAt(row, 0).toString();
        Component owner = dialogOwner();
        if (!confirm(owner, "删除用户", "确定要永久删除用户“" + name + "”吗？此操作无法撤销。")) return;
        try (Connection c = connection();
             PreparedStatement ps = c.prepareStatement("DELETE FROM " + TABLE + " WHERE username=?")) {
            ps.setString(1, name);
            ps.executeUpdate();
        } catch (Exception ex) {
            error(owner, Util.describe(ex));
            return;
        }
        reload();
        status.accept("已删除用户“" + name + "”。");
    }
}
