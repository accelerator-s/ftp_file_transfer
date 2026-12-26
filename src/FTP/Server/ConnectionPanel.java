package FTP.Server;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static FTP.Util.ShellIcon.*;
import static FTP.Util.WinUI.*;

/** 选区始终绑定到会话对象，连接增减和表头排序都不会改变踢出的对象。 */
final class ConnectionPanel extends JPanel {
    private final Supplier<FtpServer> server;
    private final Supplier<ServerConfig> config;
    private final Consumer<String> status;
    private final DefaultTableModel model = model("用户名", "客户端 IP", "端口", "协议", "连接时间", "最后活动");
    private final JTable table = table(model, 108, 128, 64, 55, 142, 142);
    private final SimpleDateFormat time = new SimpleDateFormat("MM-dd HH:mm:ss");
    private List<FtpClientHandler> clients = Collections.emptyList();
    final JButton kick = button("踢出连接", STOP, 17, this::kickSelected);
    final JButton block = button("加入黑名单…", LOCK, 17, () -> editRules(false));
    final JButton allow = button("加入白名单…", CHECK, 17, () -> editRules(true));
    final JButton rules = button("IP 黑白名单…", LOCK, 17, () -> editRules(null));

    ConnectionPanel(Supplier<FtpServer> server, Supplier<ServerConfig> config, Consumer<String> status) {
        super(new BorderLayout());
        this.server = server;
        this.config = config;
        this.status = status;
        table.setAutoCreateRowSorter(true);
        table.setDefaultRenderer(Object.class, new Cells() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean selected,
                    boolean focus, int row, int column) {
                super.getTableCellRendererComponent(t, v, selected, focus, row, column);
                setToolTipText(String.valueOf(v));
                return this;
            }
        });
        JScrollPane pane = scroll(table);
        pane.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent e) {
                int width = pane.getViewport().getWidth();
                table.setAutoResizeMode(width < px(639) ? JTable.AUTO_RESIZE_OFF : JTable.AUTO_RESIZE_ALL_COLUMNS);
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> updateActions());
        table.addMouseListener(new MouseAdapter() {
            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int row = table.rowAtPoint(e.getPoint());
                if (row < 0) table.clearSelection();
                else if (!table.isRowSelected(row)) table.setRowSelectionInterval(row, row);
                JPopupMenu menu = new JPopupMenu();
                for (JButton b : new JButton[]{kick, block, allow, rules}) {
                    if (b == rules) menu.addSeparator();
                    JMenuItem entry = new JMenuItem(b.getText(), b.getIcon());
                    entry.setEnabled(b.isEnabled());
                    entry.addActionListener(event -> b.doClick());
                    handCursor(entry);
                    menu.add(entry);
                }
                menu.show(table, e.getX(), e.getY());
            }
            @Override public void mousePressed(MouseEvent e) { popup(e); }
            @Override public void mouseReleased(MouseEvent e) { popup(e); }
        });
        add(pane);
        updateActions();
    }

    private void updateActions() {
        boolean selected = table.getSelectedRowCount() > 0;
        kick.setEnabled(selected);
        block.setEnabled(selected);
        allow.setEnabled(selected);
    }

    private Set<FtpClientHandler> selection() {
        Set<FtpClientHandler> result = new LinkedHashSet<>();
        for (int row : table.getSelectedRows()) result.add(clients.get(table.convertRowIndexToModel(row)));
        return result;
    }

    void refresh() {
        FtpServer current = server.get();
        List<FtpClientHandler> next = current == null ? Collections.emptyList() : current.currentClients();
        List<Object[]> rows = new ArrayList<>();
        boolean changed = !clients.equals(next);
        for (FtpClientHandler c : next) {
            String name = c.getCurrentUsername();
            Object[] values = {"-".equals(name) ? "未登录" : name, c.getClientAddress(), c.clientPort(),
                    c.isTlsActive() ? "FTPS" : "FTP", time.format(new Date(c.connectedAt())),
                    time.format(new Date(c.lastActivityAt()))};
            if (!changed) {
                for (int i = 0; i < values.length; i++)
                    if (!values[i].equals(model.getValueAt(rows.size(), i))) changed = true;
            }
            rows.add(values);
        }
        if (!changed) return;
        Set<FtpClientHandler> keep = selection();
        clients = next;
        replaceRows(model, rows);
        for (int i = 0; i < clients.size(); i++) {
            if (!keep.contains(clients.get(i))) continue;
            int row = table.convertRowIndexToView(i);
            table.addRowSelectionInterval(row, row);
        }
        updateActions();
    }

    private void kickSelected() {
        FtpServer current = server.get();
        Set<FtpClientHandler> selected = selection();
        if (current == null || selected.isEmpty()) return;
        if (!confirm(this, "踢出连接", "确定断开选中的 " + selected.size() + " 个连接吗？正在进行的传输会中断。")) return;
        int count = 0;
        for (FtpClientHandler client : selected) if (current.kick(client)) count++;
        refresh();
        status.accept(count == 0 ? "所选连接已断开。" : "已踢出 " + count + " 个连接。");
    }

    void editRules(Boolean whitelist) {
        Set<String> ips = new LinkedHashSet<>();
        if (whitelist != null) {
            for (FtpClientHandler client : selection()) ips.add(client.getClientAddress());
            if (ips.isEmpty()) return;
        }
        new IpRulesDialog(SwingUtilities.getWindowAncestor(this), config.get(), server, status, ips, whitelist)
                .setVisible(true);
        refresh();
    }
}
