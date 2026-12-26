package FTP.Server;

import FTP.Util.AppInfo;
import FTP.Util.FileLogger;
import FTP.Util.ShellIcon;
import FTP.Util.TraySupport;
import FTP.Util.Util;
import FTP.Util.WinUI;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.prefs.Preferences;

import static FTP.Util.WinUI.*;
import static FTP.Util.ShellIcon.*;

/** 本机 FTP 服务器窗口。左侧选择功能，右侧提供当前视图的操作。 */
public class ServerGUI extends JFrame {
    private static final String PREF_CLOSE_ACTION = "close.action";
    private static final String CLOSE_ASK = "ask", CLOSE_TRAY = "tray", CLOSE_EXIT = "exit";
    private static final String[] TITLES = {"FTP 站点", "FTP 用户", "连接管理", "服务器日志"};
    private static final ShellIcon[] SYMBOLS = {SITE, USERS, NETWORK, LOG};
    private static final Color LINE = new Color(0xaab8c8), STRIP = new Color(0xe5edf7);
    private final Preferences prefs = Preferences.userNodeForPackage(ServerGUI.class);
    private final TraySupport tray;
    private final JLabel status = label("就绪", SERVER, 16);
    private final JLabel indicator = new JLabel(), title = new JLabel(), address = new JLabel();
    private ServerConfig config = new ServerConfig();
    private final UserPanel users = new UserPanel(status::setText, () -> config.isPasswordPolicyEnabled());
    private final DefaultTableModel events = model("时间", "类别", "内容");
    private final JTable logTable = table(events, 175, 80, 410);
    private final DefaultMutableTreeNode local = new DefaultMutableTreeNode("本机");
    private final DefaultMutableTreeNode site = new DefaultMutableTreeNode(TITLES[0]);
    private final JTree tree = new JTree(local);
    private final JPanel views = panel(new CardLayout(), PAPER);
    private final JPanel actions = panel(new BorderLayout(), PAPER);
    private final JLabel[] values = new JLabel[9];
    private final List<Integer> history = new ArrayList<>();
    private int position = -1, page;
    private final JButton back = tool("后退", BACK, () -> showPage(history.get(--position), false));
    private final JButton forward = tool("前进", FORWARD, () -> showPage(history.get(++position), false));
    private final JButton start = button("启动", START, 17, this::start);
    private final JButton stop = button("停止", STOP, 17, () -> stop(false, false));
    private final JButton restart = button("重新启动", REFRESH, 17, () -> stop(true, false));
    private final JButton edit = button("基本设置…", SETTINGS, 17, () -> settings(0));
    private final JButton guard = button("安全防护…", LOCK, 17, () -> settings(3));
    private final Timer timer = new Timer(1000, e -> { updateState(); readLog(); });
    private enum ServerState {
        STOPPED("已停止", STOP, TRAY_SERVER_STOPPED),
        STARTING("正在启动", REFRESH, TRAY_SERVER_STOPPED),
        RUNNING("已启动", START, TRAY_SERVER),
        STOPPING("正在停止", STOP, TRAY_SERVER_STOPPED),
        RESTARTING("正在重启", REFRESH, TRAY_SERVER);

        final String text;
        final ShellIcon statusIcon;
        final ShellIcon trayIcon;

        ServerState(String text, ShellIcon statusIcon, ShellIcon trayIcon) {
            this.text = text;
            this.statusIcon = statusIcon;
            this.trayIcon = trayIcon;
        }
    }

    private FtpServer server;
    private final ConnectionPanel connections = new ConnectionPanel(() -> server, () -> config, status::setText);
    private boolean listening, stopping, again, restarting, exiting, loadingLog;
    private long lastModified = -1, lastSize = -1;
    private String boundDb;

    private ServerGUI() {
        super("FTP文件传输助手 - 服务端");
        tray = new TraySupport(this, TRAY_SERVER_STOPPED, "FTP文件传输助手 - 服务端", this::buildTrayMenu);
        window(this, SERVER, 1120, 710, 880);
        tray.install();
        JPanel main = panel(new BorderLayout(), BAR);
        setContentPane(main);
        main.add(toolbar(), BorderLayout.NORTH);
        JPanel center = panel(new BorderLayout(), PAPER);
        JPanel banner = new JPanel(new BorderLayout()) {
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D)g.create();
                g2.setPaint(new GradientPaint(0, 0, new Color(0xf8fbff), 0, getHeight(), new Color(0xd3e2f4)));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        title.setFont(FONT.deriveFont(fontSize(19f)));
        title.setForeground(new Color(0x163758));
        title.setIconTextGap(px(11));
        banner.add(pad(title, 10, 14));
        banner.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE));
        center.add(banner, BorderLayout.NORTH);
        views.add(overview(), TITLES[0]);
        views.add(users, TITLES[1]);
        logTable.setAutoCreateRowSorter(true);
        views.add(connections, TITLES[2]);
        views.add(scroll(logTable), TITLES[3]);
        center.add(views);
        JPanel right = panel(new BorderLayout(), PAPER);
        right.add(heading("操作"), BorderLayout.NORTH);
        right.add(scroll(actions));
        right.setMinimumSize(new Dimension(px(155), px(100)));
        center.setMinimumSize(new Dimension(px(415), px(150)));
        JSplitPane body = split(JSplitPane.HORIZONTAL_SPLIT, center, right, getWidth() - px(420), 1);
        body.setMinimumSize(new Dimension(px(580), px(150)));
        main.add(split(JSplitPane.HORIZONTAL_SPLIT, navigation(), body, px(205), 0));
        JPanel foot = panel(new BorderLayout(), BAR);
        foot.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, LINE));
        foot.add(pad(status, 4, 9));
        foot.add(pad(indicator, 4, 13), BorderLayout.EAST);
        main.add(foot, BorderLayout.SOUTH);
        shortcut(main, "F5", this::refresh);
        shortcut(main, "alt LEFT", back::doClick);
        shortcut(main, "alt RIGHT", forward::doClick);
        addWindowListener(new WindowAdapter() {
            public void windowClosing(WindowEvent e) {
                handleWindowClosing();
            }
            public void windowClosed(WindowEvent e) {
                timer.stop();
                tray.dispose();
            }
        });
        boolean valid = load();
        showPage(0, true);
        readLog();
        timer.start();
        if (valid) start();
    }

    private JPanel toolbar() {
        JPanel top = panel(new BorderLayout(), BAR);
        JPanel nav = pad(panel(new BorderLayout(7, 0), BAR), 5, 7);
        nav.add(row(back, forward), BorderLayout.WEST);
        address.setIcon(SERVER_LEGACY.icon(px(17)));
        address.setIconTextGap(px(9));
        address.setOpaque(true);
        address.setBackground(PAPER);
        address.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LINE),
                          new javax.swing.border.EmptyBorder(px(2), px(7), px(2), px(6))));
        nav.add(address);
        nav.add(row(tool("刷新 (F5)", REFRESH, this::refresh), tool("站点主页", SITE, () -> showPage(0, true))),
                BorderLayout.EAST);
        top.add(nav, BorderLayout.NORTH);
        JMenuBar menu = new JMenuBar();
        menu.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, LINE));
        menu.setBackground(PAPER);
        JMenu file = new JMenu("文件(F)"), view = new JMenu("查看(V)"), help = new JMenu("帮助(H)");
        handCursor(file);
        handCursor(view);
        handCursor(help);
        file.setMnemonic('F');
        view.setMnemonic('V');
        help.setMnemonic('H');
        file.add(item("站点设置…", SETTINGS, () -> settings(0)));
        file.add(item("IP 黑白名单…", LOCK, () -> connections.editRules(null)));
        file.add(item("配置向导…", START, () -> runWizard(false)));
        file.add(item("窗口与托盘设置…", SETTINGS, this::openTraySettings));
        if (tray.isInstalled()) {
            file.add(item("最小化到系统托盘", MINIMIZE_TRAY, this::minimizeToTray));
        }
        file.addSeparator();
        file.add(item("退出", CLOSE, () -> requestExit(false)));
        for (int i = 0; i < TITLES.length; i++) {
            final int idx = i;
            view.add(item(TITLES[i], SYMBOLS[i], () -> showPage(idx, true)));
        }
        view.add(item("刷新", REFRESH, this::refresh));
        help.add(item("关于 FTP文件传输助手", SERVER, () -> AppInfo.showAbout(this, "服务端", SERVER)));
        menu.add(file);
        menu.add(view);
        menu.add(help);
        top.add(menu);
        return top;
    }

    private JLabel heading(String text) {
        JLabel l = new JLabel(text);
        l.setOpaque(true);
        l.setBackground(new Color(0xcedcef));
        l.setFont(FONT.deriveFont(Font.BOLD));
        l.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, LINE),
                    new javax.swing.border.EmptyBorder(px(5), px(9), px(5), px(9))));
        return l;
    }

    private JPanel navigation() {
        JPanel nav = panel(new BorderLayout(), PAPER);
        nav.setMinimumSize(new Dimension(px(135), px(100)));
        nav.add(heading("连接"), BorderLayout.NORTH);
        local.add(site);
        for (int i = 1; i < TITLES.length; i++) site.add(new DefaultMutableTreeNode(TITLES[i]));
        tree.setRowHeight(px(27));
        tree.setShowsRootHandles(true);
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            public Component getTreeCellRendererComponent(JTree t, Object v, boolean sel, boolean exp, boolean leaf, int r,
                    boolean focus) {
                super.getTreeCellRendererComponent(t, v, sel, exp, leaf, r, focus);
                Icon nodeIcon = (v == local ? COMPUTER : v == site ? SITE : SYMBOLS[site.getIndex((TreeNode)v) + 1]).icon(px(17));
                setIcon(nodeIcon);
                setDisabledIcon(getCachedDisabledIcon(nodeIcon));
                setIconTextGap(px(6));
                setOpaque(!sel && r == hoverRow(t));
                if (!sel && r == hoverRow(t)) setBackground(HOVER);
                return this;
            }
        });
        interactiveTree(tree);
        ((DefaultTreeModel)tree.getModel()).reload();
        tree.expandRow(0);
        tree.expandRow(1);
        tree.addTreeSelectionListener(e -> {
            TreeNode n = (TreeNode)tree.getLastSelectedPathComponent();
            if (n == null) return;
            int idx = n == local || n == site ? 0 : site.getIndex(n) + 1;
            if (idx != page) showPage(idx, true);
        });
        nav.add(scroll(tree));
        return nav;
    }

    private JLabel section(String text) {
        JLabel l = pad(new JLabel(text), 5, 10);
        l.setForeground(new Color(0x203e61));
        l.setBackground(STRIP);
        l.setOpaque(true);
        return l;
    }

    private JPanel overview() {
        JPanel home = panel(new BorderLayout(), PAPER);
        JPanel top = panel(new BorderLayout(), PAPER);
        JPanel features = pad(panel(new GridLayout(1, 0, 3, 0), PAPER), 9, 6);
        JButton[] featureBtns = {
                button("基本设置", SETTINGS, 35, () -> settings(0)),
                button("连接限制", NETWORK, 35, () -> settings(1)),
                button("SSL 设置", LOCK, 35, () -> settings(2)),
                button("安全防护", LOCK, 35, () -> settings(3)),
                button("FTP 用户", USERS, 35, () -> showPage(1, true)),
                button("连接管理", NETWORK, 35, () -> showPage(2, true)),
                button("服务器日志", LOG, 35, () -> showPage(3, true))
        };
        String[] featureLabels = {"基本设置", "连接限制", "SSL 设置", "安全防护", "FTP 用户", "连接管理", "服务器日志"};
        for (int i = 0; i < featureBtns.length; i++) {
            featureBtns[i].setToolTipText(featureLabels[i]);
            features.add(featureBtns[i]);
        }
        features.addComponentListener(new ComponentAdapter() {
            private Boolean compact;
            @Override public void componentResized(ComponentEvent e) {
                boolean next = features.getWidth() > 0 && features.getWidth() < px(520);
                if (compact != null && compact == next) return;
                compact = next;
                for (int i = 0; i < featureBtns.length; i++) {
                    featureBtns[i].setText(next ? "" : featureLabels[i]);
                }
                features.revalidate();
                features.repaint();
            }
        });
        top.add(section("FTP"), BorderLayout.NORTH);
        top.add(features);
        top.add(section("站点信息"), BorderLayout.SOUTH);
        home.add(top, BorderLayout.NORTH);
        String[] fields = {"站点状态", "监听地址", "控制端口", "共享目录", "当前连接数", "被动端口范围", "FTPS", "安全防护", "空闲超时"};
        JPanel info = panel(new GridBagLayout(), PAPER);
        for (int i = 0; i < fields.length; i++) {
            JLabel name = pad(new JLabel(fields[i]), 5, 14);
            name.setForeground(MUTED);
            JLabel value = values[i] = pad(new JLabel(), 5, 15);
            value.setMinimumSize(new Dimension(px(90), px(25)));
            if (i == 3) {
                value.setForeground(LINK);
                handCursor(value);
                value.addMouseListener(new MouseAdapter() {
                    @Override public void mouseClicked(MouseEvent e) {
                        if (SwingUtilities.isLeftMouseButton(e)) browse(config.getRootDirectory());
                    }
                    @Override public void mouseEntered(MouseEvent e) {
                        value.setOpaque(true);
                        value.setBackground(HOVER);
                    }
                    @Override public void mouseExited(MouseEvent e) {
                        value.setOpaque(false);
                        value.setBackground(PAPER);
                    }
                });
            }
            GridBagConstraints c = new GridBagConstraints();
            c.gridx = 0;
            c.gridy = i;
            c.fill = GridBagConstraints.BOTH;
            info.add(name, c);
            c.gridx = 1;
            c.weightx = 1;
            info.add(value, c);
        }
        JPanel content = panel(new BorderLayout(), PAPER);
        content.add(info, BorderLayout.NORTH);
        JPanel recent = panel(new BorderLayout(), PAPER);
        recent.add(section("最近的服务器日志"), BorderLayout.NORTH);
        JTable recentEvents = table(events, 175, 80, 410);
        recentEvents.setPreferredScrollableViewportSize(new Dimension(px(340), px(76)));
        recent.add(scroll(recentEvents));
        content.add(recent);
        home.add(scroll(content));
        return home;
    }

    private void showPage(int target, boolean remember) {
        page = target;
        if (remember && (position < 0 || history.get(position) != target)) {
            history.subList(position + 1, history.size()).clear();
            history.add(target);
            position++;
        }
        back.setEnabled(position > 0);
        forward.setEnabled(position < history.size() - 1);
        tree.setSelectionPath(new TreePath((page == 0 ? site : (DefaultMutableTreeNode)site.getChildAt(page - 1)).getPath()));
        address.setText("本机    >    FTP 站点" + (page == 0 ? "" : "    >    " + TITLES[page]));
        title.setText(page == 0 ? "FTP 站点主页" : TITLES[page]);
        title.setIcon(SYMBOLS[page].icon(px(33)));
        ((CardLayout)views.getLayout()).show(views, TITLES[page]);
        actions.removeAll();
        JPanel items = panel(new GridLayout(0, 1), PAPER);
        if (server != null && !stopping && listening) status.setText("正在监听端口 " + config.getControlPort());
        if (page == 1) {
            String db = config.getUsersDatabase();
            if (!db.isEmpty() && !users.isBound()) {
                boundDb = users.bind(db) ? db : null;
            }
            items.add(section("管理用户"));
            items.add(users.add);
            items.add(users.change);
            items.add(users.toggle);
            items.add(users.remove);
            users.reload();
        }
        if (page == 2) {
            items.add(section("管理连接"));
            items.add(connections.kick);
            items.add(connections.block);
            items.add(connections.allow);
            status.setText("连接管理");
        }
        if (page == 3) {
            status.setText("服务器日志（最多显示最近 500 条）");
            items.add(section("服务器日志"));
            items.add(button("打开日志文件夹", FOLDER, 17, () -> browse("logs")));
        }
        items.add(section("管理站点"));
        items.add(start);
        items.add(stop);
        items.add(restart);
        items.add(section("编辑站点"));
        items.add(edit);
        items.add(guard);
        items.add(connections.rules);
        if (page != 2) items.add(button("连接管理", NETWORK, 17, () -> showPage(2, true)));
        items.add(button("打开共享目录", FOLDER, 17, () -> browse(config.getRootDirectory())));
        if (page != 1) items.add(button("FTP 用户", USERS, 17, () -> showPage(1, true)));
        if (page != 3) items.add(button("查看日志", LOG, 17, () -> showPage(3, true)));
        items.add(section("常用操作"));
        items.add(button("刷新", REFRESH, 17, this::refresh));
        items.add(button("托盘与关闭设置…", SETTINGS, 17, this::openTraySettings));
        for (Component c : items.getComponents()) if (c instanceof JButton) {
                JButton b = (JButton)c;
                b.setHorizontalAlignment(SwingConstants.LEFT);
                b.setForeground(LINK);
                pad(b, 5, 12);
            }
        actions.add(items, BorderLayout.NORTH);
        actions.revalidate();
        actions.repaint();
        updateState();
    }

    private boolean load() {
        try {
            ServerConfig loaded = new ServerConfig();
            loaded.loadFromPreferences();
            config = loaded;
            String db = config.getUsersDatabase();
            if (!db.equals(boundDb) || (!db.isEmpty() && !users.isBound())) {
                boundDb = users.bind(db) ? db : null;
            }
            updateState();
            return true;
        } catch (Exception e) {
            status.setText("无法读取站点设置，" + Util.describe(e));
            return false;
        }
    }

    private void refresh() {
        if (server == null && !load()) return;
        if (page == 1) users.reload();
        lastModified = -1;
        readLog();
        updateState();
    }

    private void settings(int tab) {
        if (server != null) {
            JOptionPane.showMessageDialog(this, "请先停止站点，再修改设置。", "站点设置",
                                          JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            if (new SiteSettings(config, () -> runWizard(false)).edit(this, tab) && load()) {
                status.setText("已保存站点设置。");
            }
        } catch (Exception e) {
            error(this, Util.describe(e));
        }
    }

    private boolean runWizard(boolean firstRun) {
        if (!firstRun && server != null) {
            JOptionPane.showMessageDialog(this, "请先停止站点，再运行配置向导。", "配置向导",
                                          JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        ensureVisibleSync();
        boolean trayReady = tray.isInstalled() || tray.install();
        boolean done = new ServerSetupWizard(config, firstRun, getCloseAction(), trayReady, this::setCloseAction)
                .run(this);
        if (done && load()) {
            status.setText(firstRun ? "已完成初始化配置。" : "已保存向导配置。");
        }
        return done;
    }

    private void browse(String path) {
        try {
            File dir = new File(path);
            if (!dir.isDirectory()) throw new IOException("找不到文件夹 " + path);
            Desktop.getDesktop().open(dir);
        } catch (Exception e) {
            error(this, Util.describe(e));
        }
    }

    private void updateState() {
        ServerState st = currentState();
        boolean idle = st == ServerState.STOPPED;
        start.setEnabled(idle);
        edit.setEnabled(idle);
        guard.setEnabled(idle);
        stop.setEnabled(st == ServerState.RUNNING);
        restart.setEnabled(st == ServerState.RUNNING);
        String state = st.text;
        if (page == 2) connections.refresh();
        int active = server == null ? 0 : server.connections();
        String count = active + "（上限 " + config.getMaxConnections() + "）";
        indicator.setText(state + "     " + config.getBindAddress() + ":" + config.getControlPort() + "     连接 " + count);
        setCursor(Cursor.getPredefinedCursor(
                st == ServerState.STOPPING || st == ServerState.RESTARTING ? Cursor.WAIT_CURSOR : Cursor.DEFAULT_CURSOR));
        values[0].setText(state);
        values[0].setIcon(st.statusIcon.icon(px(16)));
        values[1].setText(config.getBindAddress());
        values[2].setText(Integer.toString(config.getControlPort()));
        File rootDir = new File(config.getRootDirectory());
        String fullRoot;
        try {
            fullRoot = rootDir.getCanonicalPath();
        } catch (IOException ex) {
            fullRoot = rootDir.getAbsolutePath();
        }
        values[3].setText(fullRoot);
        values[4].setText(active + (config.getMaxConnectionsPerIp() > 0
                ? "（总上限 " + config.getMaxConnections() + "，单 IP 上限 " + config.getMaxConnectionsPerIp() + "）"
                : "（总上限 " + config.getMaxConnections() + "）"));
        String range = config.getPassivePortMin() == 0 ? "自动分配" : config.getPassivePortMin() + " – " + config.getPassivePortMax();
        values[5].setText(config.getPassivePublicIp().isEmpty() ? range : range + "（" + config.getPassivePublicIp() + "）");
        if (!config.isTlsEnabled()) {
            values[6].setText("未启用");
        } else if (config.isTlsRequired()) {
            values[6].setText(config.isTlsDataRequired() ? "仅允许加密连接（控制与数据）" : "仅允许加密连接（控制）");
        } else {
            values[6].setText(config.isTlsDataRequired() ? "已启用（要求数据加密）" : "已启用");
        }
        List<String> guards = new ArrayList<>();
        if (config.isAuthThrottleEnabled()) guards.add("登录限流");
        if (config.isPassiveIpCheck()) guards.add("数据IP校验");
        if (!config.isActiveModeAllowed()) guards.add("禁用主动模式");
        if (config.isSymlinkDeny()) guards.add("禁符号链接");
        if (config.isPasswordPolicyEnabled()) guards.add("密码策略");
        if (config.isIpAllowlistEnabled()) guards.add("IP白名单");
        else if (config.isIpBlocklistEnabled()) guards.add("IP黑名单");
        if (config.getMaxUploadMb() > 0) guards.add("上传≤" + config.getMaxUploadMb() + "MB");
        values[7].setText(guards.isEmpty() ? "未启用" : String.join("、", guards));
        long timeout = config.getSessionTimeout();
        values[8].setText(timeout == 0 ? "不限" : timeout % 1000 == 0 ? timeout / 1000 + " 秒" : timeout + " 毫秒");
        for (JLabel l : values) l.setToolTipText(l.getText());
        values[3].setToolTipText("点击打开：" + fullRoot);
        tray.setIcon(st.trayIcon);
        tray.setTooltip("FTP文件传输助手 - 服务端\n" + state + " "
                + config.getBindAddress() + ":" + config.getControlPort() + " · 连接 " + active);
        tray.rebuildMenu();
    }

    private ServerState currentState() {
        if (restarting || (server != null && stopping && again)) return ServerState.RESTARTING;
        if (server == null) return ServerState.STOPPED;
        if (stopping) return ServerState.STOPPING;
        return listening ? ServerState.RUNNING : ServerState.STARTING;
    }

    private String serverStateText() {
        return currentState().text;
    }

    private String getCloseAction() {
        String action = prefs.get(PREF_CLOSE_ACTION, CLOSE_ASK);
        if (CLOSE_TRAY.equals(action) || CLOSE_EXIT.equals(action)) return action;
        return CLOSE_ASK;
    }

    private void setCloseAction(String action) {
        prefs.put(PREF_CLOSE_ACTION, action);
        try {
            prefs.flush();
        } catch (Exception ignored) {}
    }

    private void ensureVisibleSync() {
        if (!isVisible()) setVisible(true);
        int st = getExtendedState();
        if ((st & Frame.ICONIFIED) != 0) setExtendedState(st & ~Frame.ICONIFIED);
        toFront();
        requestFocus();
    }

    private List<TraySupport.MenuEntry> buildTrayMenu() {
        int active = server == null ? 0 : server.connections();
        String summary = "状态：" + serverStateText() + "（"
                + config.getBindAddress() + ":" + config.getControlPort() + "，连接 " + active + "）";
        return Arrays.asList(
                TraySupport.MenuEntry.status(summary),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("显示主窗口", SERVER, true, true, tray::restoreWindow),
                TraySupport.MenuEntry.action("最小化到系统托盘", MINIMIZE_TRAY, isVisible(), this::minimizeToTray),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("FTP 站点主页", SITE, true, () -> { tray.restoreWindow(); showPage(0, true); }),
                TraySupport.MenuEntry.action("FTP 用户", USERS, true, () -> { tray.restoreWindow(); showPage(1, true); }),
                TraySupport.MenuEntry.action("连接管理", NETWORK, true, () -> { tray.restoreWindow(); showPage(2, true); }),
                TraySupport.MenuEntry.action("服务器日志", LOG, true, () -> { tray.restoreWindow(); showPage(3, true); }),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("启动站点", START, start.isEnabled(), this::start),
                TraySupport.MenuEntry.action("停止站点", STOP, stop.isEnabled(), () -> stop(false, false)),
                TraySupport.MenuEntry.action("重新启动站点", REFRESH, restart.isEnabled(), () -> stop(true, false)),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("打开共享目录", FOLDER, true, () -> browse(config.getRootDirectory())),
                TraySupport.MenuEntry.action("窗口与托盘设置…", SETTINGS, true, () -> {
                    ensureVisibleSync();
                    openTraySettings();
                }),
                TraySupport.MenuEntry.separator(),
                TraySupport.MenuEntry.action("退出", CLOSE, true, () -> requestExit(false))
        );
    }

    private void minimizeToTray() {
        if (!tray.isInstalled() && !tray.install()) {
            JOptionPane.showMessageDialog(this,
                    "当前桌面环境不支持系统托盘，已为您最小化到任务栏。",
                    "系统托盘", JOptionPane.INFORMATION_MESSAGE);
            setExtendedState(getExtendedState() | Frame.ICONIFIED);
            return;
        }
        tray.hideWindow("FTP文件传输助手 - 服务端",
                server != null ? "服务端仍在后台运行，可在系统托盘图标中恢复窗口或退出。"
                               : "窗口已最小化到系统托盘，可在托盘图标中恢复或退出。");
    }

    private void handleWindowClosing() {
        String action = getCloseAction();
        if (CLOSE_TRAY.equals(action)) {
            if (tray.isInstalled() || tray.install()) {
                minimizeToTray();
                return;
            }
            // 系统托盘不可用时回退为询问，避免窗口消失且无法恢复。
            showCloseChoiceDialog();
            return;
        }
        if (CLOSE_EXIT.equals(action)) {
            requestExit(true);
            return;
        }
        showCloseChoiceDialog();
    }

    private void showCloseChoiceDialog() {
        boolean trayReady = tray.isInstalled() || tray.install();
        JRadioButton toTray = new JRadioButton("最小化到系统托盘（保持程序在后台运行）");
        JRadioButton exitNow = new JRadioButton("直接退出（停止站点并关闭程序）");
        toTray.setOpaque(false);
        exitNow.setOpaque(false);
        handCursor(toTray);
        handCursor(exitNow);
        ButtonGroup group = new ButtonGroup();
        group.add(toTray);
        group.add(exitNow);
        JCheckBox remember = new JCheckBox("不再提示");
        remember.setOpaque(false);
        handCursor(remember);

        JPanel content = panel(new GridLayout(0, 1, 0, px(6)), BAR);
        content.add(new JLabel(server != null
                ? "FTP 站点仍在运行，请选择关闭窗口时的操作："
                : "请选择关闭服务端窗口时的操作："));
        content.add(toTray);
        content.add(exitNow);
        if (trayReady) {
            toTray.setSelected(true);
        } else {
            toTray.setEnabled(false);
            exitNow.setSelected(true);
            JLabel warn = new JLabel("当前桌面环境不支持系统托盘。");
            warn.setForeground(WinUI.ERROR);
            content.add(warn);
        }
        content.add(remember);

        int choice = JOptionPane.showConfirmDialog(this, content, "关闭服务端窗口",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, SERVER_LEGACY.icon(px(32)));
        if (choice != JOptionPane.OK_OPTION) return;

        if (toTray.isSelected() && trayReady) {
            if (remember.isSelected()) setCloseAction(CLOSE_TRAY);
            minimizeToTray();
        } else if (exitNow.isSelected()) {
            if (remember.isSelected()) setCloseAction(CLOSE_EXIT);
            requestExit(true);
        }
    }

    private void openTraySettings() {
        boolean trayReady = tray.isInstalled() || tray.install();
        String current = getCloseAction();
        JRadioButton askOpt = new JRadioButton("每次关闭窗口时询问");
        JRadioButton trayOpt = new JRadioButton("最小化到系统托盘");
        JRadioButton exitOpt = new JRadioButton("直接退出");
        askOpt.setOpaque(false);
        trayOpt.setOpaque(false);
        exitOpt.setOpaque(false);
        handCursor(askOpt);
        handCursor(trayOpt);
        handCursor(exitOpt);
        ButtonGroup group = new ButtonGroup();
        group.add(askOpt);
        group.add(trayOpt);
        group.add(exitOpt);
        if (CLOSE_TRAY.equals(current)) trayOpt.setSelected(true);
        else if (CLOSE_EXIT.equals(current)) exitOpt.setSelected(true);
        else askOpt.setSelected(true);

        JPanel content = panel(new GridLayout(0, 1, 0, px(6)), BAR);
        JLabel trayStatus = new JLabel(trayReady ? "系统托盘状态：可用" : "系统托盘状态：当前桌面环境不支持");
        trayStatus.setForeground(trayReady ? new Color(0x137335) : WinUI.ERROR);
        content.add(trayStatus);
        content.add(new JLabel("关闭主窗口时："));
        content.add(askOpt);
        content.add(trayOpt);
        content.add(exitOpt);
        if (!trayReady) {
            trayOpt.setEnabled(false);
            if (trayOpt.isSelected()) askOpt.setSelected(true);
        }
        JLabel hint = new JLabel("选择“每次关闭窗口时询问”可重新启用“不再提示”前的弹窗。");
        hint.setForeground(MUTED);
        content.add(hint);

        int choice = JOptionPane.showConfirmDialog(this, content, "窗口与托盘设置",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, SETTINGS.icon(px(28)));
        if (choice != JOptionPane.OK_OPTION) return;
        String selected = trayOpt.isSelected() ? CLOSE_TRAY : exitOpt.isSelected() ? CLOSE_EXIT : CLOSE_ASK;
        setCloseAction(selected);
        status.setText("已保存窗口与托盘设置。");
    }

    private void requestExit(boolean skipIdleConfirm) {
        if (server == null) {
            restarting = false;
            again = false;
            dispose();
        } else if (stopping) {
            exiting = true;
            again = false;
            restarting = false;
            status.setText("正在停止 FTP 站点…");
            updateState();
        } else {
            stop(false, true, skipIdleConfirm);
        }
    }

    private void start() {
        start(false);
    }

    private boolean start(boolean fromRestart) {
        if (server != null) return false;
        if (!load()) {
            if (fromRestart) {
                restarting = false;
                updateState();
            }
            return false;
        }
        if (config.getControlPort() >= 1 && config.getControlPort() <= 65535) {
            try (java.net.ServerSocket probe = new java.net.ServerSocket(
                    config.getControlPort(), 1, config.getBindInetAddress())) {
                // 仅探测端口是否可用，随后立即关闭交给 FtpServer 正式监听。
            } catch (java.net.BindException busy) {
                restarting = false;
                String msg = "端口 " + config.getControlPort() + "（" + config.getBindAddress()
                        + "）已被其他程序占用，已阻止启动。\n请先关闭占用该端口的程序，或在“基本设置”中更换控制端口。";
                status.setText("启动失败：端口 " + config.getControlPort() + " 已被占用。");
                updateState();
                error(this, msg);
                return false;
            } catch (IOException ignored) {
                // 其他网络异常交由正式启动流程统一提示。
            }
        }
        FtpServer instance = new FtpServer();
        server = instance;
        listening = false;
        stopping = false;
        restarting = fromRestart;
        status.setText(fromRestart ? "正在重新启动 FTP 站点…" : "正在启动 FTP 站点…");
        updateState();
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws Exception {
                instance.serve(config, () -> SwingUtilities.invokeLater(() -> {
                    if (server != instance || stopping) return;
                    listening = true;
                    restarting = false;
                    status.setText("正在监听端口 " + config.getControlPort());
                    updateState();
                    readLog();
                }));
                return null;
            }
            protected void done() {
                if (server != instance) return;
                boolean restartNow = again && !exiting;
                boolean exitNow = exiting;
                server = null;
                listening = false;
                stopping = false;
                again = false;
                Throwable failure = null;
                try {
                    get();
                } catch (ExecutionException e) {
                    failure = e.getCause();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (exitNow) {
                    exiting = false;
                    restarting = false;
                    updateState();
                    readLog();
                    dispose();
                    return;
                }
                if (restartNow) {
                    restarting = true;
                    readLog();
                    if (!start(true)) {
                        restarting = false;
                        updateState();
                    }
                    return;
                }
                restarting = false;
                if (failure != null) {
                    if (isPortInUse(failure)) {
                        status.setText("启动失败：端口 " + config.getControlPort() + " 已被占用。");
                        updateState();
                        error(ServerGUI.this, "端口 " + config.getControlPort() + "（" + config.getBindAddress()
                                + "）已被其他程序占用，已阻止启动。\n请先关闭占用该端口的程序，或在“基本设置”中更换控制端口。");
                    } else {
                        status.setText("服务器出错，" + (failure instanceof Exception ? Util.describe(
                                (Exception) failure) : failure.toString()));
                    }
                } else {
                    status.setText("FTP 站点已停止。");
                }
                updateState();
                readLog();
            }
        }.execute();
        return true;
    }

    private static boolean isPortInUse(Throwable t) {
        Throwable cur = t;
        while (cur != null) {
            if (cur instanceof java.net.BindException) return true;
            cur = cur.getCause();
        }
        return false;
    }

    private void stop(boolean restartAfter, boolean exitAfter) {
        stop(restartAfter, exitAfter, false);
    }

    private void stop(boolean restartAfter, boolean exitAfter, boolean skipIdleConfirm) {
        if (server == null || stopping) return;
        boolean needConfirm = server.connections() > 0 || (exitAfter && !skipIdleConfirm);
        if (needConfirm) {
            ensureVisibleSync();
            if (!confirm(this, "停止 FTP 站点",
                    (exitAfter ? "退出程序会停止站点。" : "") + "所有客户端连接都会断开，确定要继续吗？"))
                return;
        }
        stopping = true;
        again = restartAfter;
        exiting = exitAfter;
        restarting = restartAfter;
        status.setText(restartAfter ? "正在重新启动 FTP 站点…" : "正在停止 FTP 站点…");
        updateState();
        FtpServer current = server;
        new Thread(current::stop, "FTP-stop").start();
    }

    /** 只读日志末尾。关闭站点后仍能查看最近的记录。 */
    private void readLog() {
        File file = FileLogger.getLogFile();
        long modified = file.lastModified(), size = file.length();
        if (loadingLog || !file.isFile() || (modified == lastModified && size == lastSize)) return;
        loadingLog = true;
        new SwingWorker<List<String[]>, Void>() {
            protected List<String[]> doInBackground() throws IOException {
                List<String[]> result = new ArrayList<>();
                try(RandomAccessFile input = new RandomAccessFile(file, "r")) {
                    long offset = Math.max(0, size - 128 * 1024);
                    input.seek(offset);
                    byte[] data = new byte[(int)(size - offset)];
                    input.readFully(data);
                    String[] lines = new String(data, StandardCharsets.UTF_8).split("\\r?\\n");
                    for (int i = lines.length - 1; i >= 0 && result.size() < 500; i--) {
                        String line = lines[i];
                        int end = line.indexOf("] ", 23);
                        if (line.startsWith("[") && end > 23)
                            result.add(new String[] {line.substring(1, 20), line.substring(23, end), line.substring(end + 2)});
                    }
                }
                return result;
            }
            protected void done() {
                loadingLog = false;
                try {
                    List<String[]> rows = get();
                    replaceRows(events, rows);
                    lastModified = modified;
                    lastSize = size;
                } catch (Exception e) {
                    status.setText("无法读取日志，" + Util.describe(e));
                }
            }
        }.execute();
    }

    public static void launch() {
        WinUI.launch(() -> {
            if (!ServerConfig.isInitialized()) {
                ServerConfig defaults = new ServerConfig();
                Preferences p = Preferences.userNodeForPackage(ServerGUI.class);
                String closePref = p.get(PREF_CLOSE_ACTION, CLOSE_ASK);
                boolean done = new ServerSetupWizard(defaults, true, closePref, TraySupport.isAvailable(), action -> {
                    p.put(PREF_CLOSE_ACTION, action);
                    try {
                        p.flush();
                    } catch (Exception ignored) {}
                }).run(null);
                if (!done) {
                    System.exit(0);
                    return;
                }
            }
            new ServerGUI().setVisible(true);
        });
    }
}
