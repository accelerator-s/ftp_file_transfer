package FTP.Client;

import FTP.Util.AppInfo;
import FTP.Util.ShellIcon;
import FTP.Util.TraySupport;
import FTP.Util.Util;
import org.apache.commons.net.ftp.FTPFile;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;
import javax.swing.tree.*;
import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.dnd.DragSource;
import java.awt.event.*;
import java.io.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;

import static FTP.Util.WinUI.*;
import static FTP.Util.ShellIcon.*;

/** 资源管理器式的 FTP 客户端。 */
public class ClientGUI extends JFrame {
    private final JTextField host = field(new JTextField("127.0.0.1", 10));
    private final JTextField port = field(new JTextField("2121", 5));
    private final JTextField user = field(new JTextField(9));
    private final JPasswordField password = field(new JPasswordField(9));
    private final JComboBox<String> mode = new JComboBox<>(new String[] {"被动模式", "主动模式"});
    private final JCheckBox tls = new JCheckBox("启用 FTPS");
    private final JCheckBox rememberPwd = new JCheckBox("记住密码");
    private final JButton connect = button("断开连接", NETWORK, 32, this::connect);
    private final JButton upload = button("上传", UPLOAD, 32, this::upload);
    private final JButton download = button("下载", DOWNLOAD, 32, this::download);
    private final JButton create = button("新建文件夹", NEW_FOLDER, 32, this::mkdir);
    private final JButton rename = button("重命名", RENAME, 32, this::rename);
    private final JButton delete = button("删除", DELETE, 32, this::delete);
    private final JButton open = button("打开", FOLDER, 16, this::open);
    private FileTransfer clipboard;
    private final JButton cut = button("剪切", CUT, 16, () -> remember(true));
    private final JButton copyFiles = button("复制", COPY, 16, () -> remember(false));
    private final JButton paste = button("粘贴", PASTE, 16, this::pasteHere);
    private final JButton copy = button("复制路径", COPY, 16, this::copyPath);
    private final JButton properties = button("属性", ShellIcon.PROPERTIES, 16, this::properties);
    private List<String> history = new ArrayList<>();
    private int index = -1;
    private String path = "/";
    private final JButton back = tool("后退 (Alt+←)", BACK, () -> navigate(history.get(index - 1), index - 1));
    private final JButton next = tool("前进 (Alt+→)", FORWARD, () -> navigate(history.get(index + 1), index + 1));
    private final JButton up = tool("向上一级 (Alt+↑)", UP, () -> navigate(parentOf(path), -1));
    private final JButton refresh = tool("刷新 (F5)", REFRESH, this::refresh);
    private final JTextField address = new JTextField();
    private final JPanel crumbs = row();
    private final JPanel location = panel(new BorderLayout(), PAPER);
    private final JTextField filter = new JTextField(14) {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getText().isEmpty() && !hasFocus()) {
                FontMetrics fm = g.getFontMetrics();
                g.setColor(MUTED);
                g.drawString("搜索当前文件夹", px(6), (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            }
        }
    };
    private final JPanel ribbon = panel(new CardLayout(), BAR);
    private final JPanel tabs = row();
    private final DefaultTableModel files = model("名称", "修改日期", "类型", "大小");
    private final JTable table = table(files, 340, 190, 153, 110);
    private final TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(files);
    private final DefaultMutableTreeNode root = new DefaultMutableTreeNode("FTP 服务器");
    private final JTree tree = new JTree(root);
    private final JLabel empty = new JLabel("", SwingConstants.CENTER);
    private final JLabel state = label("", NETWORK, 16), selection = new JLabel();
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JTextPane log = new JTextPane();
    private final JPanel logPane = panel(new BorderLayout(), PAPER);
    private final JCheckBox showLog = new JCheckBox("操作记录");
    private JSplitPane vertical, horizontal;
    private final List<Connection> connections = new ArrayList<>();
    private Connection active;
    private RemoteFiles session;
    private boolean busy, updatingTree;
    private final Map<ShellIcon, Icon> icons = new EnumMap<>(ShellIcon.class);
    private final Map<JButton, String> buttonLabels = new IdentityHashMap<>();
    private final List<JLabel> homeGroupLabels = new ArrayList<>();
    private final List<JLabel> viewGroupLabels = new ArrayList<>();
    private final int[] homeTierWidths = new int[5];
    private int homeTier = -1;
    private boolean applyingTier;
    private String connectLabel = "连接";
    private Dimension connectFullSize;
    private Dimension connectIconSize;
    private JButton[] homeStackedButtons;
    private JButton[] homeBigButtons;
    private JPanel homePanel;
    private JPanel viewPanel;
    private JPanel loginGrid;
    private Component optionsStrut;
    private final TraySupport tray;
    private ClientPrefs prefs;
    private java.nio.file.Path previewTempDir;

    public ClientGUI() {
        super("FTP文件传输助手 - 客户端");
        tray = new TraySupport(this, TRAY_CLIENT, "FTP文件传输助手 - 客户端", this::buildTrayMenu);
        window(this, NETWORK, 1150, 740, 560);
        tray.install();
        prefs = ClientPrefs.load();
        JPanel main = panel(new BorderLayout(), PAPER);
        setContentPane(main);
        JPanel top = panel(new BorderLayout(), PAPER);
        top.add(tabs, BorderLayout.NORTH);
        top.add(ribbon, BorderLayout.CENTER);
        top.add(addressBar(), BorderLayout.SOUTH);
        main.add(top, BorderLayout.NORTH);
        horizontal = split(JSplitPane.HORIZONTAL_SPLIT, sidebar(), details(), px(214), 0);
        vertical = split(JSplitPane.VERTICAL_SPLIT, horizontal, logPane(), getHeight() - px(355), 1);
        main.add(vertical, BorderLayout.CENTER);
        buildRibbon();
        applyPreferences();
        progress.setPreferredSize(new Dimension(px(140), px(16)));
        progress.setStringPainted(true);
        progress.setForeground(new Color(0x16a348));
        JPanel status = panel(new BorderLayout(), BAR);
        status.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, RULE));
        status.add(row(pad(selection, 4, 14), progress), BorderLayout.WEST);
        status.add(pad(state, 4, 14), BorderLayout.EAST);
        main.add(status, BorderLayout.SOUTH);
        shortcut(main, "F5", refresh::doClick);
        shortcut(main, "alt LEFT", back::doClick);
        shortcut(main, "alt RIGHT", next::doClick);
        shortcut(main, "alt UP", up::doClick);
        shortcut(main, "control L", this::editAddress);
        shortcut(main, "control F", () -> filter.requestFocusInWindow());
        shortcut(main, "control shift N", create::doClick);
        bind("ENTER", open);
        bind("F2", rename);
        bind("DELETE", delete);
        for (String modifier : new String[]{"control ", "meta "}) {
            bind(modifier + "C", copyFiles);
            bind(modifier + "X", cut);
            bind(modifier + "V", paste);
            tree.getInputMap().put(KeyStroke.getKeyStroke(modifier + "V"), "pasteFiles");
            tree.getActionMap().put("pasteFiles", table.getActionMap().get(modifier + "V"));
            shortcut(main, modifier + "V", () -> {
                if (!(getFocusOwner() instanceof javax.swing.text.JTextComponent)) paste.doClick();
            });
        }
        shortcut(main, "ESCAPE", () -> { if (!busy) setClipboard(null); });
        table.setDragEnabled(true);
        table.setDropMode(DropMode.ON);
        tree.setDropMode(DropMode.ON);
        table.setTransferHandler(new Drops(null));
        tree.setTransferHandler(new Drops(null));
        up.setTransferHandler(new Drops(null));
        DragSource ds = DragSource.getDefaultDragSource();
        ds.addDragSourceListener(dragCursorUpdater);
        ds.addDragSourceMotionListener(dragCursorUpdater);
        for (JTextField input : new JTextField[] {host, port, user, password}) input.addActionListener(
                e -> connect.doClick());
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                if (busy) {
                    ensureVisibleSync();
                    if (!confirm(ClientGUI.this, "退出", "操作还未完成，确定要退出吗？")) return;
                }
                if (!connections.isEmpty()) saveConnections();
                dispose();
            }
            @Override public void windowClosed(WindowEvent e) {
                DragSource ds = DragSource.getDefaultDragSource();
                ds.removeDragSourceListener(dragCursorUpdater);
                ds.removeDragSourceMotionListener(dragCursorUpdater);
                for (Connection c : connections) c.remote.close();
                connections.clear();
                cleanupPreviewTemp();
                tray.dispose();
            }
        });
        reset();
        List<ServerLogin> saved = ClientPrefs.savedServers();
        if (!saved.isEmpty()) {
            showLogin(saved.get(0));
            if (prefs.autoConnect) SwingUtilities.invokeLater(() -> restoreServers(saved));
        }
    }

    private static final class Connection {
        final ServerLogin login;
        final RemoteFiles remote;
        final List<String> history = new ArrayList<>();
        final DefaultMutableTreeNode treeNode;
        String path = "/", filter = "";
        int index = -1;
        FileTransfer clipboard;

        Connection(ServerLogin login, RemoteFiles remote) {
            this.login = login;
            this.remote = remote;
            this.treeNode = new DefaultMutableTreeNode(this);
        }
    }

    private String serverTitle(Connection c) {
        String addr = c.login.host + ":" + c.login.port;
        long sameAddr = connections.stream()
                .filter(o -> o.login.host.equalsIgnoreCase(c.login.host) && o.login.port == c.login.port)
                .count();
        return sameAddr > 1 ? c.login.user + " @ " + addr : addr;
    }

    private void showLogin(ServerLogin login) {
        host.setText(login.host);
        port.setText(String.valueOf(login.port));
        user.setText(login.user);
        mode.setSelectedIndex(login.passive ? 0 : 1);
        tls.setSelected(login.tls);
        rememberPwd.setSelected(login.remember);
        password.setText(login.password);
    }

    private void applyPreferences() {
        if (session == null) showLogin(new ServerLogin(prefs.defaultHost, prefs.defaultPort,
                prefs.defaultUser, prefs.savedPassword, prefs.passiveMode, prefs.tlsEnabled, prefs.rememberPassword));
        showLog.setSelected(prefs.showLog);
        toggleLog();
        table.setRowHeight(px(prefs.compactList ? 22 : 27));
    }

    private void saveConnections() {
        List<ServerLogin> logins = new ArrayList<>();
        if (active != null) logins.add(active.login);
        for (Connection c : connections) if (c != active) logins.add(c.login);
        ClientPrefs.saveServers(logins);
    }

    private void activate(Connection next) {
        if (busy || (next != null && !connections.contains(next))) return;
        if (active != null) {
            active.path = path;
            active.filter = filter.getText();
            active.index = index;
            active.clipboard = clipboard;
        }
        active = next;
        session = next == null ? null : next.remote;
        path = next == null ? "/" : next.path;
        index = next == null ? -1 : next.index;
        history = next == null ? new ArrayList<>() : next.history;
        clipboard = next == null ? null : next.clipboard;
        table.clearSelection();
        replaceRows(files, Collections.emptyList());
        filter.setText(next == null ? "" : next.filter);
        if (next != null) showLogin(next.login);
        syncTreeSelection(Collections.emptyList());
        showPath();
        updateControls();
        selectTab("主页");
        if (next != null) {
            refresh();
            table.requestFocusInWindow();
        }
    }

    private void newConnection() {
        if (busy) return;
        ServerLogin login = new NewConnectionDialog(this, prefs).prompt();
        if (login != null) connectTo(login);
    }

    private void restoreServers(List<ServerLogin> saved) {
        List<ServerLogin> requests = new ArrayList<>();
        for (ServerLogin login : saved) {
            if (!login.password.isEmpty()) {
                requests.add(login);
                continue;
            }
            JPasswordField input = field(new JPasswordField(20));
            JCheckBox remember = new JCheckBox("记住密码", login.remember);
            handCursor(remember);
            if (JOptionPane.showConfirmDialog(this, stack(new JLabel(login.label()), row(new JLabel("密码  "), input),
                    remember), "恢复连接", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION)
                continue;
            char[] chars = input.getPassword();
            requests.add(new ServerLogin(login.host, login.port, login.user, new String(chars),
                    login.passive, login.tls, remember.isSelected()));
            Arrays.fill(chars, '\0');
        }
        if (!requests.isEmpty()) connectAll(requests);
    }

    // 各服务器独立建立连接。全部结束后按原顺序逐一提示，避免多个模态窗口嵌套。
    private void connectAll(List<ServerLogin> logins) {
        busy = true;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        state.setText("正在连接…");
        updateControls();
        Connection[] opened = new Connection[logins.size()];
        String[] errors = new String[logins.size()];
        class Batch {
            int remaining = logins.size();

            void finished() {
                if (--remaining != 0) return;
                busy = false;
                setCursor(Cursor.getDefaultCursor());
                Connection first = null;
                for (Connection c : opened) {
                    if (c == null) continue;
                    if (!isDisplayable()) {
                        c.remote.close();
                        continue;
                    }
                    connections.add(c);
                    if (first == null) first = c;
                    record("已连接 " + c.login.label(), LINK);
                }
                if (!isDisplayable()) return;
                if (first != null) {
                    activate(first);
                    saveConnections();
                } else updateControls();
                for (int j = 0; j < errors.length; j++) {
                    if (errors[j] == null) continue;
                    String msg = "连接 " + logins.get(j).label() + " 失败，" + errors[j];
                    record(msg, FTP.Util.WinUI.ERROR);
                    error(ClientGUI.this, msg);
                }
            }
        }
        Batch batch = new Batch();
        for (int i = 0; i < logins.size(); i++) {
            int slot = i;
            ServerLogin login = logins.get(i);
            new SwingWorker<Connection, Void>() {
                @Override protected Connection doInBackground() throws IOException {
                    return new Connection(login, login.open());
                }
                @Override protected void done() {
                    try {
                        opened[slot] = get();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        errors[slot] = "连接已取消。";
                    } catch (ExecutionException ex) {
                        Throwable cause = ex.getCause();
                        errors[slot] = cause instanceof Exception ? Util.describe((Exception)cause) : cause.toString();
                    }
                    batch.finished();
                }
            }.execute();
        }
    }

    private void openSettings() {
        ensureVisibleSync();
        if (new ClientSettings(prefs, () -> runWizard(false)).edit(this)) {
            applyPreferences();
            record("已保存客户端设置", LINK);
        }
    }

    private void runWizard(boolean firstRun) {
        ensureVisibleSync();
        if (new ClientSetupWizard(prefs, firstRun).run(this)) {
            applyPreferences();
            record(firstRun ? "已完成初始化配置" : "已保存向导配置", LINK);
        }
    }

    private void bind(String key, JButton b) {
        table.getInputMap().put(KeyStroke.getKeyStroke(key), key);
        table.getActionMap().put(key, new AbstractAction() {
            public void actionPerformed(ActionEvent e) {
                b.doClick();
            }
        });
    }

    private void buildRibbon() {
        JButton menu = button("文件", null, 0, () -> {
            JPopupMenu popup = new JPopupMenu();
            popup.add(item("新建连接…", NETWORK, this::newConnection)).setEnabled(!busy);
            if (!connections.isEmpty()) {
                popup.addSeparator();
                for (Connection c : connections) {
                    String caption = c.login.label() + (c.login.passive ? "  被动" : "  主动");
                    JMenuItem entry = item(caption, c == active ? CHECK : SERVER_LEGACY, () -> activate(c));
                    entry.setEnabled(!busy && c != active);
                    popup.add(entry);
                }
            }
            popup.addSeparator();
            popup.add(item("上传文件…", UPLOAD, upload::doClick)).setEnabled(upload.isEnabled());
            popup.add(item("下载到…", DOWNLOAD, download::doClick)).setEnabled(download.isEnabled());
            popup.addSeparator();
            popup.add(item("设置…", SETTINGS, this::openSettings));
            popup.add(item("配置向导…", START, () -> runWizard(false)));
            if (tray.isInstalled()) {
                popup.addSeparator();
                popup.add(item("最小化到系统托盘", MINIMIZE_TRAY, this::minimizeToTray));
            }
            popup.addSeparator();
            popup.add(item("关于 FTP文件传输助手", NETWORK, () -> AppInfo.showAbout(this, "客户端", NETWORK)));
            popup.addSeparator();
            popup.add(item("退出", CLOSE, () -> dispatchEvent(new WindowEvent(this, WindowEvent.WINDOW_CLOSING))));
            popup.show(tabs, 0, tabs.getHeight());
        });
        menu.setOpaque(true);
        menu.setBackground(BLUE);
        menu.setForeground(PAPER);
        menu.setRolloverEnabled(false);
        menu.setFocusable(false);
        tabs.add(pad(menu, 4, 19));
        for (String title : new String[] {"主页", "查看"}) {
            JButton tab = button(title, null, 0, () -> selectTab(title));
            tabs.add(pad(tab, 4, 18));
        }
        ribbon.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, RULE));
        homeStackedButtons = new JButton[] {cut, copyFiles, paste, open, copy, properties};
        homeBigButtons = new JButton[] {upload, download, delete, rename, create};
        for (JButton b : homeStackedButtons) {
            buttonLabels.put(b, b.getText());
            b.setToolTipText(b.getText());
        }
        for (JButton b : homeBigButtons) {
            buttonLabels.put(b, b.getText());
            b.setToolTipText(b.getText());
        }
        JPanel home = row();
        homePanel = home;
        JPanel login = panel(new GridBagLayout(), null);
        loginGrid = login;
        // 固定两种连接状态下的占位，避免切换文字后功能区折行。
        connect.setText("断开连接");
        connectFullSize = connect.getPreferredSize();
        connect.setText("");
        connectIconSize = connect.getPreferredSize();
        connect.setText("断开连接");
        connect.setPreferredSize(connectFullSize);
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        for (JTextField input : new JTextField[] {host, user, password}) {
            int w = windows ? (input == host ? 104 : 84) : (input == host ? 124 : 110);
            input.setPreferredSize(new Dimension(px(w), px(26)));
            input.setDisabledTextColor(MUTED);
        }
        port.setDisabledTextColor(MUTED);
        mode.setPreferredSize(new Dimension(px(96), px(26)));
        handCursor(mode);
        tls.setOpaque(false);
        tls.setToolTipText("启用 FTPS（使用 TLS 加密控制连接）");
        handCursor(tls);
        rememberPwd.setOpaque(false);
        rememberPwd.setToolTipText("记住密码");
        handCursor(rememberPwd);
        JPanel optionsRow = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        optionsRow.add(tls);
        optionsStrut = Box.createHorizontalStrut(windows ? px(4) : px(8));
        optionsRow.add(optionsStrut);
        optionsRow.add(rememberPwd);
        Component[][] cells = {{new JLabel("服务器"), host, new JLabel("用户名"), user, mode},
            {new JLabel("端口"), port, new JLabel("密码"), password, optionsRow}
        };
        for (int y = 0; y < 2; y++) {
            for (int x = 0; x < 5; x++) {
                GridBagConstraints c = new GridBagConstraints();
                c.gridx = x;
                c.gridy = y;
                int hGap = windows ? px(2) : px(4);
                c.insets = new Insets(px(3), hGap, px(3), hGap);
                c.fill = GridBagConstraints.HORIZONTAL;
                login.add(cells[y][x], c);
            }
        }
        home.add(group("服务器连接", homeGroupLabels, login, connect));
        home.add(group("传输", homeGroupLabels, upload, download));
        home.add(group("组织", homeGroupLabels, stack(cut, copyFiles, paste), delete, rename, create));
        home.add(group("文件", homeGroupLabels, stack(open, copy, properties)));
        measureHomeTierWidths();
        RibbonScrollPane strip = new RibbonScrollPane(home);
        ribbon.add(strip, "主页");
        JCheckBox nav = new JCheckBox("导航窗格", true);
        handCursor(nav);
        handCursor(showLog);
        nav.addActionListener(e -> {
            horizontal.getLeftComponent().setVisible(nav.isSelected());
            horizontal.setDividerSize(nav.isSelected() ? Math.max(4, px(4)) : 0);
            horizontal.setDividerLocation(nav.isSelected() ? px(214) : 0);
        });
        showLog.addActionListener(e -> toggleLog());
        JButton compact = button("紧凑列表", LIST, 30, () -> table.setRowHeight(px(22)));
        JButton normal = button("详细信息", ShellIcon.PROPERTIES, 30, () -> table.setRowHeight(px(27)));
        JButton viewRefresh = button("刷新", REFRESH, 30, refresh::doClick);
        JButton viewAddr = button("转到地址", FOLDER, 30, this::editAddress);
        JButton[] viewBig = {normal, compact, viewRefresh, viewAddr};
        for (JButton b : viewBig) {
            buttonLabels.put(b, b.getText());
            b.setToolTipText(b.getText());
        }
        JPanel viewRow = row(group("窗格", viewGroupLabels, stack(nav, showLog)),
                             group("布局", viewGroupLabels, normal, compact),
                             group("当前文件夹", viewGroupLabels, viewRefresh, viewAddr));
        viewPanel = viewRow;
        RibbonScrollPane viewStrip = new RibbonScrollPane(viewRow);
        ribbon.add(viewStrip, "查看");
        int viewFullWidth = viewRow.getPreferredSize().width;
        ribbon.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                updateRibbonResponsiveness(viewBig, viewFullWidth);
            }
        });
        selectTab("主页");
        SwingUtilities.invokeLater(() -> updateRibbonResponsiveness(viewBig, viewFullWidth));
    }

    private String buttonText(JButton b) {
        return buttonLabels.getOrDefault(b, b.getText());
    }

    private void syncConnectButton() {
        boolean iconOnly = homeTier >= 3;
        connect.setText(iconOnly ? "" : connectLabel);
        connect.setToolTipText(iconOnly ? connectLabel : null);
        Dimension target = iconOnly ? connectIconSize : connectFullSize;
        if (target != null) {
            connect.setPreferredSize(target);
        }
    }

    private void applyHomeTier(int tier) {
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        homeTier = tier;
        boolean hideStackedText = tier >= 1;
        boolean hideBigText = tier >= 2;
        boolean compactLogin = tier >= 3;
        boolean hideGroupTitles = tier >= 4;

        for (JButton b : homeStackedButtons) {
            b.setText(hideStackedText ? "" : buttonLabels.get(b));
            b.setBorder(new javax.swing.border.EmptyBorder(
                    px(4), hideStackedText ? px(5) : px(8), px(4), hideStackedText ? px(5) : px(8)));
        }
        for (JButton b : homeBigButtons) {
            b.setText(hideBigText ? "" : buttonLabels.get(b));
            b.setBorder(new javax.swing.border.EmptyBorder(
                    px(4), hideBigText ? px(5) : px(8), px(4), hideBigText ? px(5) : px(8)));
        }
        syncConnectButton();

        int hostW = tier >= 4 ? 78 : tier == 3 ? 90 : (windows ? 104 : 124);
        int credW = tier >= 4 ? 54 : tier == 3 ? 66 : (windows ? 84 : 110);
        int modeW = tier >= 4 ? 74 : tier == 3 ? 80 : 96;
        host.setColumns(tier >= 4 ? 5 : tier == 3 ? 6 : 10);
        user.setColumns(tier >= 4 ? 4 : tier == 3 ? 5 : 9);
        password.setColumns(tier >= 4 ? 4 : tier == 3 ? 5 : 9);
        Dimension hostDim = new Dimension(px(hostW), px(26));
        Dimension credDim = new Dimension(px(credW), px(26));
        Dimension modeDim = new Dimension(px(modeW), px(26));
        host.setPreferredSize(hostDim);
        host.setMinimumSize(hostDim);
        user.setPreferredSize(credDim);
        user.setMinimumSize(credDim);
        password.setPreferredSize(credDim);
        password.setMinimumSize(credDim);
        mode.setPreferredSize(modeDim);
        mode.setMinimumSize(modeDim);
        tls.setText(compactLogin ? "FTPS" : "启用 FTPS");
        rememberPwd.setText(compactLogin ? "记密码" : "记住密码");
        int strutW = compactLogin ? px(2) : (windows ? px(4) : px(8));
        if (optionsStrut instanceof Box.Filler) {
            ((Box.Filler) optionsStrut).changeShape(
                    new Dimension(strutW, 0), new Dimension(strutW, 0), new Dimension(strutW, 0));
        }
        if (loginGrid != null) {
            int hGap = tier >= 4 ? px(1) : (windows || compactLogin ? px(2) : px(4));
            GridBagLayout gbl = (GridBagLayout) loginGrid.getLayout();
            for (Component comp : loginGrid.getComponents()) {
                GridBagConstraints c = gbl.getConstraints(comp);
                c.insets = new Insets(px(3), hGap, px(3), hGap);
                gbl.setConstraints(comp, c);
            }
            loginGrid.invalidate();
            for (Container p = loginGrid.getParent(); p != null && p != ribbon; p = p.getParent()) {
                p.invalidate();
            }
        }
        for (JLabel gl : homeGroupLabels) {
            gl.setVisible(!hideGroupTitles);
        }
        homePanel.invalidate();
        homePanel.revalidate();
        homePanel.repaint();
    }

    private void measureHomeTierWidths() {
        for (int t = 0; t < homeTierWidths.length; t++) {
            applyHomeTier(t);
            homeTierWidths[t] = homePanel.getPreferredSize().width;
        }
        applyHomeTier(0);
    }

    private void updateRibbonResponsiveness(JButton[] viewBig, int viewFullWidth) {
        if (applyingTier) return;
        int availW = ribbon.getWidth();
        if (availW <= 0) return;
        applyingTier = true;
        try {
            int chosen = homeTierWidths.length - 1;
            for (int t = 0; t < homeTierWidths.length; t++) {
                if (homeTierWidths[t] <= availW) {
                    chosen = t;
                    break;
                }
            }
            if (chosen != homeTier) {
                applyHomeTier(chosen);
                revalidate();
            }
            boolean compactView = availW < viewFullWidth;
            for (JButton b : viewBig) {
                b.setText(compactView ? "" : buttonLabels.get(b));
            }
            for (JLabel gl : viewGroupLabels) {
                gl.setVisible(!compactView);
            }
            if (viewPanel != null) {
                viewPanel.revalidate();
                viewPanel.repaint();
            }
        } finally {
            applyingTier = false;
        }
    }

    /** 水平滚动条出现时自动将滚动条高度纳入首选高度，避免遮挡分组标题文字。 */
    private static final class RibbonScrollPane extends JScrollPane {
        RibbonScrollPane(Component view) {
            super(view);
            setBorder(BorderFactory.createEmptyBorder());
            setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
            setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            getViewport().setBackground(BAR);
            getHorizontalScrollBar().setUnitIncrement(px(24));
            getHorizontalScrollBar().addComponentListener(new ComponentAdapter() {
                private void sync() {
                    Container p = getParent();
                    if (p != null) {
                        p.revalidate();
                        p.repaint();
                    }
                    if (p != null && p.getParent() != null) {
                        p.getParent().revalidate();
                        p.getParent().repaint();
                    }
                }
                @Override public void componentShown(ComponentEvent e) { sync(); }
                @Override public void componentHidden(ComponentEvent e) { sync(); }
            });
        }

        @Override public Dimension getPreferredSize() {
            Component view = getViewport().getView();
            Dimension vp = view != null ? view.getPreferredSize() : new Dimension(0, px(95));
            JScrollBar hsb = getHorizontalScrollBar();
            int extraH = (hsb != null && hsb.isVisible()) ? hsb.getPreferredSize().height : 0;
            return new Dimension(vp.width, vp.height + extraH);
        }
    }

    private void selectTab(String tab) {
        ((CardLayout)ribbon.getLayout()).show(ribbon, tab);
        for (int i = 1; i < tabs.getComponentCount(); i++) {
            JButton b = (JButton)tabs.getComponent(i);
            boolean active = b.getText().equals(tab);
            b.setOpaque(active);
            b.setBackground(BAR);
            b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 1, 0, 1, active ? RULE : PAPER),
                        new javax.swing.border.EmptyBorder(px(3), px(18), px(4), px(18))));
        }
    }

    private JPanel group(String title, List<JLabel> groupLabels, Component... items) {
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        JPanel p = panel(new BorderLayout(), null);
        p.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, RULE));
        JPanel body;
        if (windows) {
            // Windows 下使用不换行的横向 GridBagLayout，避免字体度量差异导致“连接”按钮折行或文本框被压缩。
            JPanel line = panel(new GridBagLayout(), null);
            for (int i = 0; i < items.length; i++) {
                GridBagConstraints gc = new GridBagConstraints();
                gc.gridx = i;
                gc.gridy = 0;
                gc.anchor = GridBagConstraints.CENTER;
                line.add(items[i], gc);
            }
            body = pad(line, 0, 5);
            int minH = px(76);
            JPanel sized = new JPanel(new BorderLayout()) {
                @Override public Dimension getPreferredSize() {
                    Dimension d = super.getPreferredSize();
                    return new Dimension(d.width, Math.max(minH, d.height));
                }
            };
            sized.setOpaque(false);
            sized.add(body, BorderLayout.CENTER);
            body = sized;
        } else {
            JPanel line = pad(row(items), 0, 7);
            int minH = px(76);
            JPanel sized = new JPanel(new BorderLayout()) {
                @Override public Dimension getPreferredSize() {
                    Dimension d = line.getPreferredSize();
                    return new Dimension(d.width, Math.max(minH, d.height));
                }
            };
            sized.setOpaque(false);
            sized.add(line, BorderLayout.CENTER);
            body = sized;
        }
        p.add(body);
        JLabel l = new JLabel(title, SwingConstants.CENTER);
        l.setFont(FONT.deriveFont(fontSize(12f)));
        l.setForeground(MUTED);
        groupLabels.add(l);
        p.add(pad(l, 1, 0), BorderLayout.SOUTH);
        return p;
    }

    private JPanel addressBar() {
        JPanel bar = pad(panel(new BorderLayout(8, 0), PAPER), 6, 8);
        bar.add(row(back, next, up), BorderLayout.WEST);
        location.setBorder(BorderFactory.createLineBorder(new Color(0xbdbdbd)));
        location.add(refresh, BorderLayout.EAST);
        location.add(crumbs);
        address.setBorder(new javax.swing.border.EmptyBorder(0, px(6), 0, px(6)));
        address.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        address.addActionListener(e -> {
            String target = address.getText().trim().replace('\\', '/');
            showPath();
            if (!target.isEmpty()) navigate(target.startsWith("/") ? target : child(path, target), -1);
        });
        address.addFocusListener(new FocusAdapter() {
            public void focusLost(FocusEvent e) {
                showPath();
            }
        });
        address.registerKeyboardAction(e -> showPath(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_FOCUSED);
        crumbs.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        crumbs.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                editAddress();
            }
        });
        bar.add(location);
        JPanel search = panel(new BorderLayout(), PAPER);
        search.setBorder(location.getBorder());
        filter.setBorder(new javax.swing.border.EmptyBorder(0, px(6), 0, px(1)));
        filter.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        filter.getDocument().addDocumentListener(new DocumentListener() {
            public void changedUpdate(DocumentEvent e) {
                apply();
            }
            public void insertUpdate(DocumentEvent e) {
                apply();
            }
            public void removeUpdate(DocumentEvent e) {
                apply();
            }
            private void apply() {
                String query = filter.getText();
                sorter.setRowFilter(query.isEmpty() ? null : RowFilter.regexFilter("(?iu)" + Pattern.quote(query), 0));
                updateControls();
            }
        });
        search.add(filter);
        search.add(tool("搜索当前文件夹 (Ctrl+F)", FIND, () -> filter.requestFocusInWindow()), BorderLayout.EAST);
        bar.add(search, BorderLayout.EAST);
        return bar;
    }

    private void editAddress() {
        if (session == null || busy) return;
        location.remove(crumbs);
        location.add(address);
        location.revalidate();
        location.repaint();
        address.setText(path);
        address.requestFocusInWindow();
        address.selectAll();
    }

    private void showPath() {
        location.remove(address);
        crumbs.removeAll();
        if (session == null) crumbs.add(pad(label("FTP 服务器", NETWORK, 16), 3, 8));
        else {
            addCrumb(endpoint(), NETWORK, "/");
            String part = "/";
            for (String name : RemoteFiles.parts(path)) {
                part = child(part, name);
                String target = part;
                crumbs.add(label("", NEXT, 11));
                addCrumb(name, null, target);
            }
        }
        location.add(crumbs);
        location.revalidate();
        location.repaint();
    }

    private void addCrumb(String name, ShellIcon icon, String target) {
        JButton button = button(name, icon, 16, () -> navigate(target, -1));
        button.setTransferHandler(new Drops(target));
        crumbs.add(button);
    }

    private Connection connectionOf(TreePath node) {
        if (node == null || connections.isEmpty() || node.getPathCount() < 2) return null;
        Object second = node.getPathComponent(1);
        if (second instanceof DefaultMutableTreeNode) {
            Object uo = ((DefaultMutableTreeNode) second).getUserObject();
            if (uo instanceof Connection) return (Connection) uo;
        }
        return null;
    }

    private String treeFolder(TreePath node) {
        if (node == null) return "/";
        int start = connections.isEmpty() ? 1 : 2;
        String folder = "/";
        for (int i = start; i < node.getPathCount(); i++) {
            folder = child(folder, node.getPathComponent(i).toString());
        }
        return folder;
    }

    private JScrollPane sidebar() {
        tree.setRowHeight(px(28));
        tree.setShowsRootHandles(true);
        tree.setBorder(new javax.swing.border.EmptyBorder(px(6), px(2), 0, 0));
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            public Component getTreeCellRendererComponent(JTree t, Object v, boolean sel, boolean exp, boolean leaf, int r,
                    boolean focus) {
                super.getTreeCellRendererComponent(t, v, sel, exp, leaf, r, focus);
                DefaultMutableTreeNode node = v instanceof DefaultMutableTreeNode ? (DefaultMutableTreeNode) v : null;
                Object uo = node != null ? node.getUserObject() : null;
                boolean isServerNode = (v == root) || (uo instanceof Connection);
                Icon nodeIcon = icon(isServerNode ? NETWORK : FOLDER);
                if (uo instanceof Connection) {
                    Connection conn = (Connection) uo;
                    setText(serverTitle(conn));
                    setFont(conn == active ? FONT.deriveFont(Font.BOLD) : FONT);
                } else {
                    setFont(FONT);
                    if (node != null && !isServerNode) {
                        TreePath tp = new TreePath(node.getPath());
                        Connection owner = connectionOf(tp);
                        if (owner == active && isCut(treeFolder(tp))) {
                            nodeIcon = getCachedDisabledIcon(nodeIcon);
                            setForeground(MUTED);
                        }
                    }
                }
                setIcon(nodeIcon);
                setDisabledIcon(getCachedDisabledIcon(nodeIcon));
                setIconTextGap(px(7));
                setOpaque(!sel && r == hoverRow(t));
                if (!sel && r == hoverRow(t)) setBackground(HOVER);
                return this;
            }
        });
        interactiveTree(tree);
        tree.addMouseListener(new MouseAdapter() {
            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                TreePath node = tree.getPathForLocation(e.getX(), e.getY());
                if (node == null) return;
                Connection target = connectionOf(node);
                String folder = treeFolder(node);
                JPopupMenu menu = new JPopupMenu();
                if (target != null && target != active) {
                    JMenuItem switchItem = item("切换到 " + serverTitle(target), NETWORK, () -> {
                        if (busy) return;
                        if (!folder.equals(target.path)) {
                            target.path = folder;
                            target.index = -1;
                        }
                        activate(target);
                    });
                    switchItem.setEnabled(!busy);
                    menu.add(switchItem);
                } else {
                    JMenuItem entry = item("粘贴", PASTE, () -> transfer(clipboard, folder));
                    entry.setEnabled(canPaste(folder));
                    if (!entry.isEnabled()) entry.setCursor(noDropCursor());
                    menu.add(entry);
                }
                menu.show(tree, e.getX(), e.getY());
            }
            @Override public void mousePressed(MouseEvent e) { popup(e); }
            @Override public void mouseReleased(MouseEvent e) { popup(e); }
        });
        tree.addTreeSelectionListener(e -> {
            TreePath selected = tree.getSelectionPath();
            if (updatingTree || selected == null || busy || session == null) return;
            Connection target = connectionOf(selected);
            String folder = treeFolder(selected);
            if (target != null && target != active) {
                if (!folder.equals(target.path)) {
                    target.path = folder;
                    target.index = -1;
                }
                activate(target);
                return;
            }
            navigate(folder, -1);
        });
        return scroll(tree);
    }

    private void updateTree(FTPFile[] entries) {
        List<FTPFile> dirs = new ArrayList<>();
        for (FTPFile f : entries) if (f.isDirectory()) dirs.add(f);
        syncTreeSelection(dirs);
    }

    private void syncTreeSelection(List<FTPFile> activeDirs) {
        updatingTree = true;
        try {
            // 记录当前已展开的所有路径，避免重加载时收起其他服务器的目录树
            Set<TreePath> expanded = new LinkedHashSet<>();
            Enumeration<TreePath> ex = tree.getExpandedDescendants(new TreePath(root.getPath()));
            if (ex != null) {
                while (ex.hasMoreElements()) expanded.add(ex.nextElement());
            }

            if (connections.isEmpty()) {
                root.removeAllChildren();
                root.setUserObject("FTP 服务器");
                tree.setRootVisible(true);
                ((DefaultTreeModel) tree.getModel()).reload();
                tree.setSelectionPath(new TreePath(root.getPath()));
                return;
            }

            tree.setRootVisible(false);
            // 同步根节点下的所有已连接服务器节点（保留各自已缓存的子目录）
            for (int i = root.getChildCount() - 1; i >= 0; i--) {
                DefaultMutableTreeNode childNode = (DefaultMutableTreeNode) root.getChildAt(i);
                Object uo = childNode.getUserObject();
                if (!(uo instanceof Connection) || !connections.contains(uo)) {
                    root.remove(i);
                }
            }
            for (int i = 0; i < connections.size(); i++) {
                Connection c = connections.get(i);
                if (c.treeNode.getParent() != root) {
                    root.insert(c.treeNode, Math.min(i, root.getChildCount()));
                }
            }

            DefaultMutableTreeNode currentNode = null;
            if (active != null) {
                currentNode = folderNode(active.treeNode, path, true);
                if (!activeDirs.isEmpty() || currentNode.getChildCount() == 0) {
                    currentNode.removeAllChildren();
                    for (FTPFile f : activeDirs) {
                        currentNode.add(new DefaultMutableTreeNode(f.getName()));
                    }
                }
            }

            ((DefaultTreeModel) tree.getModel()).reload();
            for (TreePath tp : expanded) {
                tree.expandPath(tp);
            }
            for (Connection c : connections) {
                tree.expandPath(new TreePath(c.treeNode.getPath()));
            }
            if (currentNode != null) {
                TreePath activePath = new TreePath(currentNode.getPath());
                tree.expandPath(activePath);
                tree.setSelectionPath(activePath);
                tree.scrollPathToVisible(activePath);
            }
        } finally {
            updatingTree = false;
        }
    }

    private DefaultMutableTreeNode folderNode(DefaultMutableTreeNode base, String folder, boolean createMissing) {
        DefaultMutableTreeNode current = base;
        for (String name : RemoteFiles.parts(folder)) {
            DefaultMutableTreeNode found = null;
            for (int i = 0; i < current.getChildCount(); i++)
                if (current.getChildAt(i).toString().equals(name)) found = (DefaultMutableTreeNode)current.getChildAt(i);
            if (found == null && !createMissing) return null;
            if (found == null) current.add(found = new DefaultMutableTreeNode(name));
            current = found;
        }
        return current;
    }

    private Icon icon(ShellIcon kind) {
        return icons.computeIfAbsent(kind, k -> k.icon(px(18)));
    }

    private JPanel details() {
        table.setRowSorter(sorter);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        sorter.setComparator(0, (FTPFile a, FTPFile b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            return java.text.Collator.getInstance(Locale.CHINA).compare(a.getName(), b.getName());
        });
        sorter.setComparator(3, Comparator.<Long>naturalOrder());
        table.setDefaultRenderer(Object.class, new Cells() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int r,
                    int c) {
                super.getTableCellRendererComponent(t, v, sel, focus, r, c);
                setHorizontalAlignment(c == 3 ? RIGHT : LEFT);
                setIcon(null);
                FTPFile file = (FTPFile)t.getValueAt(r, 0);
                boolean faded = isCut(child(path, file.getName()));
                if (faded) setForeground(new Color(0x969696));
                if (t.getDropLocation() != null && t.getDropLocation().getRow() == r) setBackground(SELECT);
                if (c == 0) {
                    Icon image = icon(fileIcon(file));
                    setIcon(faded ? getCachedDisabledIcon(image) : image);
                    setText(file.getName());
                } else if (c == 3) setText(formatSize((Long)v));
                return this;
            }
        });
        sorter.setStringConverter(new TableStringConverter() {
            public String toString(TableModel m, int r, int c) {
                return c == 0 ? ((FTPFile)m.getValueAt(r, c)).getName() : String.valueOf(m.getValueAt(r, c));
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> updateControls());
        table.addMouseListener(new MouseAdapter() {
            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                JPopupMenu menu = new JPopupMenu();
                int row = table.rowAtPoint(e.getPoint());
                if (row < 0) table.clearSelection();
                else if (!table.isRowSelected(row)) table.setRowSelectionInterval(row, row);
                String folder = row >= 0 && table.getSelectedRowCount() == 1 ? folderAt(row) : null;
                JButton[] menuButtons = {open, download, upload, cut, copyFiles, paste, create, rename, delete, copy, properties, refresh};
                ShellIcon[] menuIcons = {FOLDER, DOWNLOAD, UPLOAD, CUT, COPY, PASTE, NEW_FOLDER, RENAME, DELETE, COPY, ShellIcon.PROPERTIES, REFRESH};
                for (int i = 0; i < menuButtons.length; i++) {
                    JButton b = menuButtons[i];
                    if (b == cut || b == create || b == copy) menu.addSeparator();
                    boolean into = b == paste && folder != null;
                    JMenuItem item = item(b == refresh ? "刷新" : buttonText(b), menuIcons[i],
                            into ? () -> transfer(clipboard, folder) : b::doClick);
                    item.setEnabled(into ? canPaste(folder) : b.isEnabled());
                    if (!item.isEnabled()) item.setCursor(noDropCursor());
                    menu.add(item);
                }
                menu.show(table, e.getX(), e.getY());
            }
            public void mousePressed(MouseEvent e) {
                int r = table.rowAtPoint(e.getPoint());
                if (r < 0) table.clearSelection();
                else if (SwingUtilities.isRightMouseButton(e) && !table.isRowSelected(r)) table.setRowSelectionInterval(r, r);
                popup(e);
            }
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && !e.isControlDown()
                        && !e.isMetaDown() && !e.isShiftDown() && table.rowAtPoint(e.getPoint()) >= 0) open();
            }
        });
        table.setLayout(new GridBagLayout());
        empty.setForeground(MUTED);
        empty.setVerticalTextPosition(JLabel.BOTTOM);
        empty.setHorizontalTextPosition(JLabel.CENTER);
        empty.setIconTextGap(px(12));
        table.add(empty);
        JPanel detail = panel(new BorderLayout(), PAPER);
        detail.add(scroll(table));
        return detail;
    }

    private JPanel logPane() {
        log.setEditable(false);
        log.setBackground(PAPER);
        log.setBorder(new javax.swing.border.EmptyBorder(px(4), px(12), px(4), px(12)));
        JPanel head = panel(new BorderLayout(), BAR);
        head.add(pad(label("操作记录", LOG, 16), 3, 10), BorderLayout.WEST);
        head.add(row(button("清空", null, 0, () -> log.setText("")), tool("关闭操作记录", CLOSE, showLog::doClick)),
                 BorderLayout.EAST);
        logPane.add(head, BorderLayout.NORTH);
        logPane.add(scroll(log));
        return logPane;
    }

    private void toggleLog() {
        logPane.setVisible(showLog.isSelected());
        vertical.setDividerSize(showLog.isSelected() ? Math.max(4, px(4)) : 0);
        vertical.setDividerLocation(showLog.isSelected() ? Math.max(px(130), vertical.getHeight() - px(145)) : vertical.getHeight());
    }

    private void record(String text, Color color) {
        javax.swing.text.StyledDocument doc = log.getStyledDocument();
        javax.swing.text.SimpleAttributeSet style = new javax.swing.text.SimpleAttributeSet();
        try {
            javax.swing.text.StyleConstants.setForeground(style, MUTED);
            doc.insertString(doc.getLength(), LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "     ", style);
            javax.swing.text.StyleConstants.setForeground(style, color);
            doc.insertString(doc.getLength(), text + "\n", style);
            if (doc.getLength() > 50000) doc.remove(0, 10000);
            log.setCaretPosition(doc.getLength());
        } catch (javax.swing.text.BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String extension(FTPFile f) {
        String s = f.getName();
        int dot = s.lastIndexOf('.');
        return dot > 0 ? s.substring(dot + 1).toUpperCase(Locale.ROOT) : "";
    }

    private static ShellIcon fileIcon(FTPFile f) {
        if (f.isDirectory()) return FOLDER;
        switch (extension(f)) {
            case "PDF":
                return PDF;
            case "DOC":
            case "DOCX":
            case "RTF":
            case "ODT":
                return WORD;
            case "XLS":
            case "XLSX":
            case "CSV":
            case "TSV":
            case "ODS":
                return EXCEL;
            case "PPT":
            case "PPTX":
            case "ODP":
                return POWERPOINT;
            case "MD":
            case "MARKDOWN":
                return MARKDOWN;
            case "PNG":
            case "JPG":
            case "JPEG":
            case "GIF":
            case "BMP":
            case "WEBP":
            case "ICO":
            case "SVG":
            case "TIF":
            case "TIFF":
                return IMAGE;
            case "ZIP":
            case "7Z":
            case "RAR":
            case "GZ":
            case "TAR":
            case "BZ2":
            case "XZ":
            case "TGZ":
                return ARCHIVE;
            case "LOG":
                return LOG;
            case "JAVA":
            case "PY":
            case "SH":
            case "BAT":
            case "CMD":
            case "SQL":
            case "HTML":
            case "HTM":
            case "XML":
            case "JSON":
            case "YAML":
            case "YML":
            case "JS":
            case "TS":
            case "CSS":
            case "C":
            case "CPP":
            case "H":
            case "HPP":
            case "GO":
            case "RS":
            case "PHP":
            case "RB":
            case "KT":
            case "CS":
            case "VUE":
                return CODE;
            case "TXT":
            case "INI":
            case "CONF":
            case "CFG":
            case "PROPERTIES":
            case "TOML":
                return TEXT;
            default:
                return FILE;
        }
    }

    private static String type(FTPFile f) {
        if (f.isDirectory()) return "文件夹";
        if (extension(f).equals("TXT")) return "文本文档";
        return extension(f).isEmpty() ? "文件" : extension(f) + " 文件";
    }

    private static String formatSize(long size) {
        if (size < 0) return "";
        return String.format("%,d KB", (long)Math.ceil(size / 1024d));
    }

    private String endpoint() {
        return host.getText().trim() + ":" + port.getText().trim();
    }
    private static String child(String base, String name) {
        return (base.endsWith("/") ? base : base + "/") + name;
    }
    private static String parentOf(String s) {
        return s.lastIndexOf('/') <= 0 ? "/" : s.substring(0, s.lastIndexOf('/'));
    }

    private List<FTPFile> selected() {
        List<FTPFile> list = new ArrayList<>();
        int viewCount = table.getRowCount();
        for (int row : table.getSelectedRows()) {
            if (row >= 0 && row < viewCount) {
                list.add((FTPFile)table.getValueAt(row, 0));
            }
        }
        return list;
    }

    private void updateControls() {
        boolean online = session != null, ready = online && !busy;
        for (JComponent c : new JComponent[] {user, password, host, port, tls, mode, rememberPwd}) c.setEnabled(!online && !busy);
        connect.setEnabled(!busy);
        connectLabel = online ? "断开连接" : "连接";
        syncConnectButton();
        boolean canWrite = ready && session.canWrite();
        boolean canManageDirs = ready && session.canManageDirs();
        for (JComponent c : new JComponent[] {tree, filter, refresh, copy}) c.setEnabled(ready);
        upload.setEnabled(canWrite);
        create.setEnabled(canManageDirs);
        back.setEnabled(ready && index > 0);
        next.setEnabled(ready && index < history.size() - 1);
        up.setEnabled(ready && !path.equals("/"));
        List<FTPFile> list = selected();
        boolean single = ready && list.size() == 1;
        boolean hasDirSelected = list.stream().anyMatch(FTPFile::isDirectory);
        open.setEnabled(single);
        boolean canCopy = ready && new FileTransfer(path, list, false).allowed(session);
        cut.setEnabled(canCopy && session.permits(true, hasDirSelected));
        copyFiles.setEnabled(canCopy);
        paste.setEnabled(canPaste(path));
        rename.setEnabled(single && canManageDirs);
        properties.setEnabled(single);
        download.setEnabled(ready && !list.isEmpty() && !hasDirSelected);
        delete.setEnabled(ready && !list.isEmpty() && canWrite && (!hasDirSelected || canManageDirs));
        for (JButton button : new JButton[]{cut, copyFiles, paste, rename, create, delete, upload}) {
            if (!button.isEnabled()) button.setCursor(noDropCursor());
        }
        empty.setVisible(table.getRowCount() == 0);
        crumbs.setCursor(Cursor.getPredefinedCursor(ready ? Cursor.TEXT_CURSOR : Cursor.DEFAULT_CURSOR));
        empty.setIcon(online ? null : NETWORK.icon(px(46)));
        empty.setText(busy ? "请稍候…" : !online ? "输入用户名和密码，然后单击“连接”。" :
                      filter.getText().isEmpty() ? "此文件夹为空。" : "没有与搜索条件匹配的项。");
        selection.setText(list.size() > 1 ? "已选 " + list.size() + " 项" : "");
        if (!busy) {
            progress.setVisible(false);
            state.setText(online ? user.getText().trim() + " @ " + endpoint() + "    " + mode.getSelectedItem() +
                          (tls.isSelected() ? "    FTPS" : "") : "未连接");
            state.setIcon((online ? CHECK : NETWORK).icon(px(16)));
        }
        String traySummary = busy ? state.getText()
                : online ? user.getText().trim() + " @ " + endpoint() : "未连接";
        tray.setTooltip("FTP文件传输助手 - 客户端\n" + traySummary);
        tray.rebuildMenu();
    }

    private void ensureVisibleSync() {
        if (!isVisible()) setVisible(true);
        int st = getExtendedState();
        if ((st & Frame.ICONIFIED) != 0) setExtendedState(st & ~Frame.ICONIFIED);
        toFront();
        requestFocus();
    }

    private void minimizeToTray() {
        if (!tray.isInstalled() && !tray.install()) {
            JOptionPane.showMessageDialog(this,
                    "当前桌面环境不支持系统托盘，已为您最小化到任务栏。",
                    "系统托盘", JOptionPane.INFORMATION_MESSAGE);
            setExtendedState(getExtendedState() | Frame.ICONIFIED);
            return;
        }
        tray.hideWindow("FTP文件传输助手 - 客户端",
                session != null ? "客户端已最小化到系统托盘，连接和传输会继续在后台进行。"
                                : "窗口已最小化到系统托盘，可在托盘图标中恢复或退出。");
    }

    private List<TraySupport.MenuEntry> buildTrayMenu() {
        boolean online = session != null;
        String summary = "状态：" + (busy ? state.getText()
                : online ? user.getText().trim() + " @ " + endpoint() : "未连接");
        return Arrays.asList(
                TraySupport.MenuEntry.status(summary),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("显示主窗口", NETWORK, true, true, tray::restoreWindow),
                TraySupport.MenuEntry.action("最小化到系统托盘", MINIMIZE_TRAY, isVisible(), this::minimizeToTray),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("新建连接…", NETWORK, !busy, () -> {
                    ensureVisibleSync();
                    newConnection();
                }),
                TraySupport.MenuEntry.action("刷新目录", REFRESH, refresh.isEnabled(), refresh::doClick),
                TraySupport.MenuEntry.action("上传文件…", UPLOAD, upload.isEnabled(), () -> {
                    ensureVisibleSync();
                    upload.doClick();
                }),
                TraySupport.MenuEntry.action("下载…", DOWNLOAD, download.isEnabled(), () -> {
                    ensureVisibleSync();
                    download.doClick();
                }),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("设置…", SETTINGS, true, this::openSettings),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("退出", CLOSE, true,
                        () -> dispatchEvent(new WindowEvent(this, WindowEvent.WINDOW_CLOSING)))
        );
    }

    private void reset() {
        boolean disconnected = connections.remove(active);
        activate(null);
        if (disconnected) saveConnections();
        if (connections.isEmpty()) cleanupPreviewTemp();
    }

    private interface Work {
        void run() throws IOException;
    }

    private void runTask(String action, Work work, Runnable success) {
        runTask(action, work, success, () -> {});
    }

    private void runTask(String action, Work work, Runnable success, Runnable failure) {
        runTask(action, work, success, failure, null);
    }

    private void runTask(String action, Work work, Runnable success, Runnable failure, java.util.function.UnaryOperator<String> failureMessage) {
        if (busy) return;
        busy = true;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        state.setText("正在" + action + "…");
        updateControls();
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws IOException {
                work.run();
                return null;
            }
            protected void done() {
                busy = false;
                setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
                if (!isDisplayable()) return;
                try {
                    get();
                    success.run();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String reason = cause instanceof Exception ? Util.describe((Exception)cause) : cause.toString();
                    if (cause instanceof java.net.SocketException || cause instanceof java.net.SocketTimeoutException
                            || cause instanceof EOFException || cause instanceof org.apache.commons.net.ftp.FTPConnectionClosedException) {
                        if (session != null) session.close();
                        reset();
                    }
                    if (session != null) failure.run();
                    String msg = failureMessage == null ? action + "失败，" + reason : failureMessage.apply(reason);
                    record(msg, FTP.Util.WinUI.ERROR);
                    if (failureMessage != null || !showLog.isSelected()) error(ClientGUI.this, msg);
                } finally {
                    updateControls();
                }
            }
        }.execute();
    }

    private void connect() {
        if (session != null) {
            RemoteFiles current = session;
            runTask("断开连接", () -> {
                try {
                    current.logout();
                } catch (IOException ignored) {}
            }, () -> { reset(); record("已断开连接", MUTED); });
            return;
        }
        String server = host.getText().trim(), name = user.getText().trim();
        if (server.isEmpty() || name.isEmpty()) {
            error(this, "请填写服务器地址和用户名。");
            return;
        }
        int p;
        try {
            p = Integer.parseInt(port.getText().trim());
            if (p < 1 || p > 65535) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            error(this, "端口应在 1 到 65535 之间。");
            return;
        }
        boolean passive = mode.getSelectedIndex() == 0;
        boolean useTls = tls.isSelected();
        boolean remember = rememberPwd.isSelected();
        char[] passChars = password.getPassword();
        String pass = new String(passChars);
        java.util.Arrays.fill(passChars, '\0');
        connectTo(new ServerLogin(server, p, name, pass, passive, useTls, remember));
    }

    private void connectTo(ServerLogin login) {
        for (Connection c : connections) {
            if (c.login.sameServer(login)) {
                activate(c);
                return;
            }
        }
        connectAll(Collections.singletonList(login));
    }

    private void refresh() {
        navigate(null, -1);
    }

    private void navigate(String target, int position) {
        if (session == null || busy) return;
        RemoteFiles conn = session;
        class Listing implements Work {
            private String actual;
            private FTPFile[] entries;
            private IOException navigationError;
            public void run() throws IOException {
                if (target != null) {
                    try {
                        conn.go(target);
                    } catch (IOException e) {
                        navigationError = e;
                    }
                }
                actual = conn.path();
                entries = conn.list();
            }
            void show() {
                if (!actual.equals(path)) filter.setText("");
                path = actual;
                if (position >= 0 && history.get(position).equals(path)) index = position;
                else if (index < 0 || !history.get(index).equals(path)) {
                    history.subList(index + 1, history.size()).clear();
                    history.add(path);
                    index++;
                }
                List<Object[]> rows = new ArrayList<>(entries.length);
                for (FTPFile f : entries) {
                    String date = f.getTimestamp() == null ? "" : String.format("%tF %<tR", f.getTimestamp().getTime());
                    rows.add(new Object[] {f, date, type(f), f.isDirectory() ? -1L : f.getSize()});
                }
                table.clearSelection();
                replaceRows(files, rows);
                updateTree(entries);
                showPath();
                if (clipboard != null) {
                    String reason = !clipboard.allowed(conn) ? "账号权限已改变，已取消待粘贴的操作。"
                            : path.equals(clipboard.directory) ? clipboard.staleReason(entries) : null;
                    if (reason != null) {
                        setClipboard(null);
                        error(ClientGUI.this, reason);
                    }
                }
                if (navigationError != null) {
                    record("无法进入 " + target + "，" + Util.describe(navigationError), FTP.Util.WinUI.ERROR);
                    if (!showLog.isSelected()) error(ClientGUI.this, Util.describe(navigationError));
                }
            }
        }
        Listing listing = new Listing();
        runTask("读取目录", listing, listing::show, () -> {
            // 切换目录后 LIST 可能失败，不能保留上个目录中的可操作条目。
            table.clearSelection();
            replaceRows(files, Collections.emptyList());
            if (listing.actual == null) {
                conn.close();
                reset();
            } else {
                path = listing.actual;
                updateTree(new FTPFile[0]);
                showPath();
            }
        });
    }

    private void change(String action, Work work, String message) {
        runTask(action, work, () -> { record(message, LINK); refresh(); }, this::refresh);
    }

    private void open() {
        if (!open.isEnabled()) return;
        FTPFile f = selected().get(0);
        if (f.isDirectory()) navigate(child(path, f.getName()), -1);
        else preview(f);
    }

    private java.nio.file.Path ensurePreviewTempDir() throws IOException {
        if (previewTempDir == null || !java.nio.file.Files.isDirectory(previewTempDir)) {
            previewTempDir = java.nio.file.Files.createTempDirectory("ftp-preview-");
            FTP.Util.SecurityUtil.restrictToOwner(previewTempDir, true);
            previewTempDir.toFile().deleteOnExit();
        }
        return previewTempDir;
    }

    private void cleanupPreviewTemp() {
        java.nio.file.Path dir = previewTempDir;
        previewTempDir = null;
        if (dir == null) return;
        try {
            if (java.nio.file.Files.isDirectory(dir)) {
                try (java.util.stream.Stream<java.nio.file.Path> stream = java.nio.file.Files.walk(dir)) {
                    stream.sorted(Comparator.reverseOrder()).forEach(p -> {
                        try { java.nio.file.Files.deleteIfExists(p); } catch (IOException ignored) {}
                    });
                }
            }
        } catch (IOException ignored) {}
    }

    private java.nio.file.Path writeBytesToTemp(String fileName, byte[] bytes) throws IOException {
        java.nio.file.Path dir = ensurePreviewTempDir();
        String ext = FilePreviewWindow.extensionOf(fileName);
        String suffix = ext.matches("[a-z0-9]{1,12}") ? "." + ext : "";
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile(dir, "preview-", suffix);
        java.nio.file.Files.write(tmp, bytes);
        FTP.Util.SecurityUtil.restrictToOwner(tmp, false);
        tmp.toFile().deleteOnExit();
        return tmp;
    }

    private void preview(FTPFile f) {
        String name = f.getName();
        try {
            RemoteFiles.validate(name);
        } catch (IOException e) {
            error(this, Util.describe(e));
            return;
        }
        String ext = FilePreviewWindow.extensionOf(name);
        if (!FilePreviewWindow.canPreview(name)) {
            download();
            return;
        }
        long maxBytes = Math.max(1L, prefs.previewMaxMb) * 1024L * 1024L;
        if (f.getSize() > maxBytes) {
            error(this, "文件超过预览上限（" + prefs.previewMaxMb + " MB），请使用“下载”保存到本地查看。");
            return;
        }
        ShellIcon icon = fileIcon(f);
        String remoteDir = path;
        RemoteFiles activeSession = session;
        boolean canWrite = activeSession != null && activeSession.canWrite();
        FilePreviewWindow.SaveCallback remoteSave = canWrite ? (bytes, onSuccess, onError) -> {
            if (session != activeSession) {
                onError.accept("连接已断开。");
                return;
            }
            if (busy) {
                onError.accept("当前有其他传输任务正在进行，请稍后重试。");
                return;
            }
            busy = true;
            updateControls();
            new SwingWorker<Void, Void>() {
                @Override protected Void doInBackground() throws IOException {
                    activeSession.uploadBytesAt(remoteDir, name, bytes);
                    return null;
                }
                @Override protected void done() {
                    busy = false;
                    try {
                        get();
                        record("已保存 " + name, LINK);
                        onSuccess.run();
                        if (session == activeSession && remoteDir.equals(path)) refresh();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        onError.accept("保存已取消。");
                    } catch (ExecutionException ex) {
                        Throwable cause = ex.getCause();
                        String reason = cause instanceof Exception ? Util.describe((Exception) cause) : String.valueOf(cause);
                        onError.accept(reason);
                    } finally {
                        updateControls();
                    }
                }
            }.execute();
        } : null;
        boolean isDoc = FilePreviewWindow.isOoxmlExt(ext) || FilePreviewWindow.isLegacyOfficeOrPdf(ext);
        boolean useTemp = isDoc;

        progress.setValue(0);
        progress.setVisible(true);

        if (useTemp) {
            java.nio.file.Path[] cached = new java.nio.file.Path[1];
            runTask("准备预览 " + name, () -> {
                java.nio.file.Path dir = ensurePreviewTempDir();
                cached[0] = activeSession.downloadToTemp(f, dir, maxBytes, this::percent);
            }, () -> {
                java.nio.file.Path tempFile = cached[0];
                Runnable extOpen = () -> {
                    try {
                        FilePreviewWindow.openWithSystem(tempFile, ClientGUI.this);
                    } catch (IOException ex) {
                        error(ClientGUI.this, Util.describe(ex));
                    }
                };
                java.util.function.Consumer<File> saveAs = dest -> {
                    try {
                        java.nio.file.Files.copy(tempFile, dest.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        record("已保存 " + dest.getName(), LINK);
                    } catch (IOException ex) {
                        error(ClientGUI.this, "保存失败，" + Util.describe(ex));
                    }
                };
                if (prefs.previewOfficeExternal || FilePreviewWindow.isLegacyOfficeOrPdf(ext)) {
                    if (prefs.previewOfficeExternal && FilePreviewWindow.isExternalAllowed(ext)) {
                        try {
                            FilePreviewWindow.openWithSystem(tempFile, ClientGUI.this);
                            record("已打开 " + name, LINK);
                        } catch (IOException ex) {
                            FilePreviewWindow.showExternalCard(name, f.getSize(), icon,
                                    Util.describe(ex), tempFile, saveAs, extOpen);
                        }
                    } else {
                        FilePreviewWindow.showExternalCard(name, f.getSize(), icon,
                                "", tempFile, saveAs, extOpen);
                    }
                    return;
                }
                new SwingWorker<Object, Void>() {
                    String docxEditable = "";
                    @Override protected Object doInBackground() throws Exception {
                        if ("docx".equals(ext)) {
                            docxEditable = canWrite ? PreviewParsers.parseDocxToEditableText(tempFile) : "";
                            return PreviewParsers.parseDocxToHtml(tempFile);
                        }
                        if ("xlsx".equals(ext)) return PreviewParsers.parseXlsx(tempFile);
                        if ("pptx".equals(ext)) return PreviewParsers.parsePptx(tempFile);
                        throw new IOException("不支持预览：" + ext);
                    }
                    @Override protected void done() {
                        try {
                            Object parsed = get();
                            if ("docx".equals(ext)) {
                                FilePreviewWindow.showDocx(name, f.getSize(), icon, (String) parsed,
                                        docxEditable, canWrite, remoteSave, tempFile, saveAs, extOpen);
                            } else if ("xlsx".equals(ext)) {
                                @SuppressWarnings("unchecked")
                                List<PreviewParsers.SheetData> sheets = (List<PreviewParsers.SheetData>) parsed;
                                FilePreviewWindow.showWorkbook(name, f.getSize(), icon, sheets, tempFile, saveAs, extOpen);
                            } else if ("pptx".equals(ext)) {
                                @SuppressWarnings("unchecked")
                                List<PreviewParsers.SlideData> slides = (List<PreviewParsers.SlideData>) parsed;
                                FilePreviewWindow.showSlides(name, f.getSize(), icon, slides, tempFile, saveAs, extOpen);
                            }
                            record("已预览 " + name, LINK);
                        } catch (Exception ex) {
                            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                            FilePreviewWindow.showExternalCard(name, f.getSize(), icon,
                                    "无法解析：" + (cause instanceof Exception ? Util.describe((Exception) cause) : cause.getMessage()),
                                    tempFile, saveAs, extOpen);
                        }
                    }
                }.execute();
            });
            return;
        }

        // 文本 / 代码 / Markdown / CSV / 图片：直接静默读入内存预览
        byte[][] holder = new byte[1][];
        runTask("加载预览 " + name, () -> holder[0] = activeSession.readPreviewBytes(f, maxBytes, this::percent), () -> {
            byte[] data = holder[0];
            java.util.function.Consumer<File> saveAs = dest -> {
                try {
                    java.nio.file.Files.write(dest.toPath(), data);
                    record("已保存 " + dest.getName(), LINK);
                } catch (IOException ex) {
                    error(ClientGUI.this, "保存失败，" + Util.describe(ex));
                }
            };
            Runnable extOpen = FilePreviewWindow.isExternalAllowed(ext) ? () -> {
                try {
                    java.nio.file.Path tmp = writeBytesToTemp(name, data);
                    FilePreviewWindow.openWithSystem(tmp, ClientGUI.this);
                } catch (IOException ex) {
                    error(ClientGUI.this, Util.describe(ex));
                }
            } : null;
            try {
                if (FilePreviewWindow.isImageExt(ext)) {
                    FilePreviewWindow.showImage(name, f.getSize(), icon, data, null, saveAs, extOpen);
                } else if (FilePreviewWindow.isMarkdownExt(ext)) {
                    FilePreviewWindow.showTextOrMarkdown(name, f.getSize(), icon, data, true, canWrite, remoteSave, null, saveAs, extOpen);
                } else if (FilePreviewWindow.isDelimitedExt(ext)) {
                    FilePreviewWindow.showDelimited(name, f.getSize(), icon, data,
                            "tsv".equals(ext) ? '\t' : ',', canWrite, remoteSave, null, saveAs, extOpen);
                } else {
                    FilePreviewWindow.showTextOrMarkdown(name, f.getSize(), icon, data, false, canWrite, remoteSave, null, saveAs, extOpen);
                }
                record("已预览 " + name, LINK);
            } catch (IOException ex) {
                error(ClientGUI.this, "无法预览 " + name + "，" + Util.describe(ex));
            }
        });
    }

    static int baseNameEnd(String name, boolean isDirectory) {
        if (name == null || name.isEmpty()) return 0;
        if (isDirectory) return name.length();
        String lower = name.toLowerCase(Locale.ROOT);
        for (String compound : new String[]{".tar.gz", ".tar.bz2", ".tar.xz"}) {
            if (lower.endsWith(compound) && name.length() > compound.length()) {
                return name.length() - compound.length();
            }
        }
        int dot = name.lastIndexOf('.');
        return (dot > 0 && dot < name.length() - 1) ? dot : name.length();
    }

    private String askName(String title, String original) {
        return askName(title, original, false);
    }

    private String askName(String title, String original, boolean selectStemOnly) {
        String initial = original == null ? "" : original;
        JTextField input = field(new JTextField(initial, 26));
        int selEnd = selectStemOnly ? baseNameEnd(initial, false) : initial.length();
        JOptionPane pane = new JOptionPane(stack(new JLabel("名称"), input),
                JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
        pane.setWantsInput(false);
        JDialog dialog = pane.createDialog(this, title);
        input.addActionListener(e -> {
            pane.setValue(JOptionPane.OK_OPTION);
            dialog.setVisible(false);
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowOpened(WindowEvent e) {
                SwingUtilities.invokeLater(() -> {
                    input.requestFocusInWindow();
                    input.setSelectionStart(0);
                    input.setSelectionEnd(selEnd);
                });
            }
        });
        dialog.setVisible(true);
        dialog.dispose();
        Object value = pane.getValue();
        if (value instanceof Integer && (Integer) value == JOptionPane.OK_OPTION) {
            return input.getText();
        }
        return null;
    }

    private boolean exists(String name) {
        for (int i = 0; i < files.getRowCount(); i++)
            if (((FTPFile)files.getValueAt(i, 0)).getName().equals(name)) return true;
        return false;
    }

    private void mkdir() {
        if (session == null || !session.canManageDirs()) return;
        String name = askName("新建文件夹", "新建文件夹", false);
        if (name != null) change("新建文件夹", () -> session.mkdir(name), "新建文件夹 " + name);
    }

    private void rename() {
        if (session == null || !session.canManageDirs() || selected().isEmpty()) return;
        FTPFile target = selected().get(0);
        String old = target.getName();
        String name = askName("重命名", old, !target.isDirectory());
        if (name == null || old.equals(name)) return;
        if (exists(name)) {
            error(this, "已有同名文件或文件夹。");
            return;
        }
        change("重命名", () -> session.rename(old, name), "重命名 " + old + " → " + name);
    }

    private void delete() {
        if (session == null || !session.canWrite()) return;
        List<FTPFile> chosen = selected();
        if (chosen.isEmpty()) return;
        if (chosen.stream().anyMatch(FTPFile::isDirectory) && !session.canManageDirs()) return;
        String what = chosen.size() == 1 ? "“" + chosen.get(0).getName() + "”" : "选中的 " + chosen.size() + " 项";
        if (!confirm(this, "确认删除", "确定要从服务器永久删除" + what + "吗？")) return;
        change("删除", () -> {
            for (FTPFile f : chosen) session.delete(f);
        }, chosen.size() == 1 ? "已删除 " + chosen.get(0).getName() : "已删除所选文件和文件夹");
    }

    private void remember(boolean move) {
        FileTransfer files = new FileTransfer(path, selected(), move);
        if (!busy && files.allowed(session)) setClipboard(files);
    }

    private void setClipboard(FileTransfer files) {
        clipboard = files;
        table.repaint();
        tree.repaint();
        updateControls();
    }

    private boolean isCut(String fullPath) {
        return clipboard != null && clipboard.move && clipboard.contains(fullPath);
    }

    private boolean canPaste(String folder) {
        return !busy && clipboard != null && clipboard.allowed(session) && clipboard.accepts(folder);
    }

    private void pasteHere() {
        transfer(clipboard, path);
    }

    private FileTransfer.Choice conflict(String name, boolean replace) {
        String[] choices = replace ? new String[]{"保留两者", "替换", "跳过", "取消"}
                : new String[]{"保留两者", "跳过", "取消"};
        int choice = JOptionPane.showOptionDialog(this, "目标文件夹中已有“" + name + "”。",
                "名称冲突", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, choices, choices[0]);
        if (choice == 0) return FileTransfer.Choice.KEEP_BOTH;
        if (choice == choices.length - 2) return FileTransfer.Choice.SKIP;
        if (replace && choice == 1) return FileTransfer.Choice.REPLACE;
        return FileTransfer.Choice.CANCEL;
    }

    private void transfer(FileTransfer files, String folder) {
        RemoteFiles conn = session;
        if (busy || files == null || !files.allowed(conn) || !files.accepts(folder)) return;
        FileTransfer.Plan plan = files.new Plan(folder);
        String action = files.move ? "移动" : "复制";
        Runnable finish = () -> {
            if (files == clipboard) clipboard = plan.remaining();
            else clipboard = plan.afterDrag(clipboard);
            DefaultMutableTreeNode base = active != null ? active.treeNode : root;
            plan.completedFolders((before, after) -> {
                if (files.move) {
                    DefaultMutableTreeNode old = folderNode(base, child(files.directory, before), false);
                    if (old != null) old.removeFromParent();
                }
                folderNode(base, child(folder, after), true);
            });
            if (plan.count() > 0) record("已" + action + " " + plan.count() + " 项到 " + folder, LINK);
            refresh();
        };
        runTask(action, () -> plan.check(conn), () -> {
            if (plan.choose(this::conflict)) runTask(action, () -> plan.execute(conn), finish, finish, plan::failure);
        }, finish, plan::failure);
    }

    private String folderAt(int row) {
        if (row < 0 || row >= table.getRowCount()) return null;
        FTPFile file = (FTPFile)table.getValueAt(row, 0);
        return file.isDirectory() ? child(path, file.getName()) : null;
    }

    // 仅在本窗口内共享拖动选择，不向系统文件管理器输出路径或文件。
    private static final DataFlavor LOCAL_FILES = new DataFlavor(
            DataFlavor.javaJVMLocalObjectMimeType + ";class=java.lang.Object", "FTP 文件");
    private FileTransfer dragMove, dragCopy;
    private volatile boolean dragTargetValid, dragIsCopy;
    private final java.awt.dnd.DragSourceAdapter dragCursorUpdater = new java.awt.dnd.DragSourceAdapter() {
        private void apply(java.awt.dnd.DragSourceDragEvent e) {
            if (dragMove == null) return;
            e.getDragSourceContext().setCursor(dragTargetValid ? dragCursor(dragIsCopy) : noDropCursor());
        }
        @Override public void dragEnter(java.awt.dnd.DragSourceDragEvent e) { apply(e); }
        @Override public void dragOver(java.awt.dnd.DragSourceDragEvent e) { apply(e); }
        @Override public void dropActionChanged(java.awt.dnd.DragSourceDragEvent e) { apply(e); }
        @Override public void dragMouseMoved(java.awt.dnd.DragSourceDragEvent e) { apply(e); }
        @Override public void dragExit(java.awt.dnd.DragSourceEvent e) {
            if (dragMove == null) return;
            dragTargetValid = false;
            e.getDragSourceContext().setCursor(noDropCursor());
        }
    };

    private final class Drops extends TransferHandler {
        private final String crumb;

        Drops(String crumb) {
            this.crumb = crumb;
        }

        @Override public int getSourceActions(JComponent source) {
            return source == table && session != null && !busy ? COPY_OR_MOVE : NONE;
        }

        @Override protected Transferable createTransferable(JComponent source) {
            List<FTPFile> snapshot = selected();
            if (snapshot.isEmpty()) return null;
            dragMove = new FileTransfer(path, snapshot, true);
            dragCopy = new FileTransfer(path, snapshot, false);
            return new Transferable() {
                public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[]{LOCAL_FILES}; }
                public boolean isDataFlavorSupported(DataFlavor flavor) { return LOCAL_FILES.equals(flavor); }
                public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                    if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
                    return snapshot;
                }
            };
        }

        @Override protected void exportDone(JComponent source, Transferable data, int action) {
            dragMove = dragCopy = null;
            dragTargetValid = false;
            dragIsCopy = false;
        }

        private String destination(TransferSupport drop) {
            if (drop.getComponent() == table) {
                return folderAt(((JTable.DropLocation)drop.getDropLocation()).getRow());
            }
            if (drop.getComponent() == tree) {
                TreePath node = ((JTree.DropLocation)drop.getDropLocation()).getPath();
                if (node == null || connectionOf(node) != active) return null;
                return treeFolder(node);
            }
            return drop.getComponent() == up ? parentOf(path) : crumb;
        }

        @Override public boolean canImport(TransferSupport drop) {
            if (!drop.isDrop() || dragMove == null || busy || !drop.isDataFlavorSupported(LOCAL_FILES)) {
                dragTargetValid = false;
                return false;
            }
            int action = drop.getUserDropAction();
            if (action != MOVE && action != COPY) {
                dragTargetValid = false;
                return false;
            }
            String folder = destination(drop);
            FileTransfer files = action == MOVE ? dragMove : dragCopy;
            boolean ok = folder != null && files.allowed(session) && files.accepts(folder);
            dragTargetValid = ok;
            dragIsCopy = (action == COPY);
            return ok;
        }

        @Override public boolean importData(TransferSupport drop) {
            if (!canImport(drop)) return false;
            transfer(drop.getUserDropAction() == MOVE ? dragMove : dragCopy, destination(drop));
            return true;
        }
    }

    private void copyPath() {
        List<FTPFile> chosen = selected();
        StringJoiner paths = new StringJoiner(System.lineSeparator());
        for (FTPFile f : chosen) paths.add(child(path, f.getName()));
        String text = chosen.isEmpty() ? path : paths.toString();
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    private void properties() {
        List<FTPFile> list = selected();
        if (list.isEmpty()) return;
        FTPFile f = list.get(0);
        int row = table.getSelectedRow();
        String modified = (row >= 0 && row < table.getRowCount()) ? String.valueOf(table.getValueAt(row, 1)) : "";
        String size = f.isDirectory() ? "" : String.format("%n大小    %,d 字节", f.getSize());
        JOptionPane.showMessageDialog(this, "名称    " + f.getName() + "\n类型    " + type(
                                          f) + "\n位置    " + path + size +
                                      "\n修改日期    " + modified, "属性", JOptionPane.PLAIN_MESSAGE,
                                      fileIcon(f).icon(px(32)));
    }

    private void percent(int n) {
        SwingUtilities.invokeLater(() -> progress.setValue(n));
    }

    private void upload() {
        if (session == null || !session.canWrite()) return;
        JFileChooser chooser = fileChooser("client.upload", "client.last", null);
        chooser.setDialogTitle("上传文件");
        if (chooser.showDialog(this, "上传") != JFileChooser.APPROVE_OPTION) return;
        rememberChooserDir("client.upload", "client.last", chooser);
        File file = chooser.getSelectedFile();
        String name = askName("上传到 " + path, file.getName(), true);
        if (name == null || (exists(name) &&
                             !confirm(this, "确认替换", "服务器上已有“" + name + "”，要替换它吗？"))) return;
        progress.setValue(0);
        progress.setVisible(true);
        change("上传 " + name, () -> session.upload(file, name, this::percent), "已上传 " + name);
    }

    private void download() {
        List<FTPFile> chosen = selected();
        for (FTPFile f : chosen) {
            try {
                RemoteFiles.validate(f.getName());
            } catch (IOException e) {
                error(this, Util.describe(e));
                return;
            }
        }
        JFileChooser chooser = fileChooser("client.download", "client.last", null);
        boolean batch = chosen.size() > 1;
        chooser.setDialogTitle(batch ? "选择下载文件夹" : "另存为");
        if (batch) chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        else chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), chosen.get(0).getName()));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        rememberChooserDir("client.download", "client.last", chooser);
        List<File> targets = new ArrayList<>();
        for (FTPFile f : chosen) {
            File target = batch ? new File(chooser.getSelectedFile(), f.getName()) : chooser.getSelectedFile();
            if (target.exists() &&
                    !confirm(this, "确认替换", "“" + target.getName() + "”已存在，要替换它吗？")) return;
            targets.add(target);
        }
        progress.setValue(0);
        progress.setVisible(true);
        runTask("下载", () -> {
            for (int i = 0; i < chosen.size(); i++) {
                int start = i * 100;
                session.download(chosen.get(i), targets.get(i), n -> percent((start + n) / chosen.size()));
            }
        }, () -> record(batch ? "下载完成" : "已下载 " + targets.get(0).getName(), LINK));
    }

    public static void main(String[] args) {
        FTP.Util.WinUI.launch(() -> {
            if (!ClientPrefs.isInitialized()) {
                ClientPrefs defaults = ClientPrefs.load();
                boolean done = new ClientSetupWizard(defaults, true).run(null);
                if (!done) {
                    System.exit(0);
                    return;
                }
            }
            new ClientGUI().setVisible(true);
        });
    }
}
