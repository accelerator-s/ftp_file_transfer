package FTP.Util;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 跨平台（Windows / Linux / macOS）系统托盘支持。
 * <ul>
 *   <li>macOS 使用原生 AWT {@link PopupMenu}，兼顾菜单栏交互与系统中文渲染。</li>
 *   <li>Windows / Linux 使用 Swing {@link JPopupMenu}，提供统一外观、图标与可靠的中文显示。</li>
 * </ul>
 */
public final class TraySupport {
    private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    private static final boolean MAC = OS.contains("mac");
    private static final boolean WINDOWS = OS.startsWith("windows");
    private static final int MAX_TOOLTIP_LENGTH = 120;

    /** 托盘右键菜单项描述。 */
    public static final class MenuEntry {
        final String text;
        final ShellIcon icon;
        final boolean enabled;
        final boolean bold;
        final boolean separator;
        final boolean statusOnly;
        final Runnable action;

        private MenuEntry(String text, ShellIcon icon, boolean enabled, boolean bold,
                          boolean separator, boolean statusOnly, Runnable action) {
            this.text = text;
            this.icon = icon;
            this.enabled = enabled;
            this.bold = bold;
            this.separator = separator;
            this.statusOnly = statusOnly;
            this.action = action;
        }

        public static MenuEntry status(String text) {
            return new MenuEntry(text, null, false, false, false, true, null);
        }

        public static MenuEntry action(String text, ShellIcon icon, boolean enabled, Runnable action) {
            return new MenuEntry(text, icon, enabled, false, false, false, action);
        }

        public static MenuEntry action(String text, ShellIcon icon, boolean enabled, boolean bold, Runnable action) {
            return new MenuEntry(text, icon, enabled, bold, false, false, action);
        }

        public static MenuEntry separator() {
            return new MenuEntry("", null, false, false, true, false, null);
        }
    }

    private final JFrame frame;
    private final Supplier<List<MenuEntry>> menuSupplier;
    private ShellIcon currentIcon;
    private String currentTooltip;
    private TrayIcon trayIcon;
    private LinuxSniTray linuxSni;
    private boolean installed;
    private boolean notifiedHidden;
    private String lastMenuSignature;
    private long lastRestoreMs;
    private JDialog popupHost;
    private JPopupMenu activePopup;

    public TraySupport(JFrame frame, ShellIcon icon, String tooltip, Supplier<List<MenuEntry>> menuSupplier) {
        this.frame = frame;
        this.currentIcon = icon;
        this.currentTooltip = truncateTooltip(tooltip);
        this.menuSupplier = menuSupplier;
    }

    public static boolean isMac() {
        return MAC;
    }

    public static boolean isWindows() {
        return WINDOWS;
    }

    public static boolean isAvailable() {
        if (!MAC && !WINDOWS && !GraphicsEnvironment.isHeadless()) {
            return true;
        }
        try {
            return !GraphicsEnvironment.isHeadless() && SystemTray.isSupported();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean install() {
        if (installed) return true;
        if (GraphicsEnvironment.isHeadless()) return false;
        if (!MAC && !WINDOWS) {
            String id = "ftp-file-transfer-" + (currentIcon == ShellIcon.TRAY_CLIENT ? "client" : "server")
                    + "-" + System.nanoTime();
            LinuxSniTray sni = new LinuxSniTray(id, menuSupplier, this::restoreWindow);
            if (sni.install(currentIcon, currentTooltip)) {
                linuxSni = sni;
                installed = true;
                return true;
            }
        }
        if (!isAvailable() || !SystemTray.isSupported()) return false;
        try {
            SystemTray tray = SystemTray.getSystemTray();
            TrayIcon icon = new TrayIcon(renderTrayImage(currentIcon, tray), currentTooltip);
            // Linux XTrayIconPeer 在 Paint 时以最近邻方式缩放至 24x24 且未跟随嵌入窗口缩小，直接传精确尺寸可避免裁剪与锯齿。
            icon.setImageAutoSize(MAC || WINDOWS);
            if (MAC) {
                PopupMenu nativeMenu = buildNativeMenu(menuSupplier.get());
                icon.setPopupMenu(nativeMenu);
            } else {
                icon.addActionListener(e -> restoreWindow());
                icon.addMouseListener(new MouseAdapter() {
                    @Override public void mousePressed(MouseEvent e) {
                        if (e.isPopupTrigger()) {
                            SwingUtilities.invokeLater(() -> showSwingMenu(e));
                        }
                    }
                    @Override public void mouseReleased(MouseEvent e) {
                        if (e.isPopupTrigger()) {
                            SwingUtilities.invokeLater(() -> showSwingMenu(e));
                        }
                    }
                    @Override public void mouseClicked(MouseEvent e) {
                        if (!e.isPopupTrigger() && SwingUtilities.isLeftMouseButton(e) && e.getClickCount() >= 2) {
                            restoreWindow();
                        }
                    }
                });
            }
            tray.add(icon);
            trayIcon = icon;
            installed = true;
            return true;
        } catch (AWTException | RuntimeException ex) {
            trayIcon = null;
            installed = false;
            return false;
        }
    }

    public boolean isInstalled() {
        return installed && ((linuxSni != null && linuxSni.isActive()) || trayIcon != null);
    }

    public void setTooltip(String tooltip) {
        String text = truncateTooltip(tooltip);
        if (text.equals(currentTooltip)) return;
        currentTooltip = text;
        if (linuxSni != null && linuxSni.isActive()) {
            linuxSni.setTooltip(text);
            return;
        }
        if (trayIcon != null) {
            try {
                trayIcon.setToolTip(text);
            } catch (Exception ignored) {}
        }
    }

    public void setIcon(ShellIcon icon) {
        if (icon == null || icon == currentIcon) return;
        currentIcon = icon;
        if (linuxSni != null && linuxSni.isActive()) {
            linuxSni.setIcon(icon);
            return;
        }
        if (trayIcon != null) {
            try {
                trayIcon.setImage(renderTrayImage(icon, SystemTray.getSystemTray()));
            } catch (Exception ignored) {}
        }
    }

    public void notify(String caption, String message) {
        if (!isInstalled()) return;
        if (linuxSni != null && linuxSni.isActive()) {
            linuxSni.notify(caption, message);
            return;
        }
        try {
            trayIcon.displayMessage(caption, message, TrayIcon.MessageType.INFO);
        } catch (Exception ignored) {}
    }

    public void hideWindow(String caption, String firstTimeMessage) {
        if (!isInstalled()) return;
        hidePopup();
        frame.setVisible(false);
        rebuildMenu();
        if (!notifiedHidden && firstTimeMessage != null && !firstTimeMessage.isEmpty()) {
            notifiedHidden = true;
            notify(caption, firstTimeMessage);
        }
    }

    public void restoreWindow() {
        long now = System.currentTimeMillis();
        if (now - lastRestoreMs < 250) return;
        lastRestoreMs = now;
        hidePopup();
        SwingUtilities.invokeLater(() -> {
            if (!frame.isDisplayable()) return;
            if (!frame.isVisible()) frame.setVisible(true);
            int state = frame.getExtendedState();
            if ((state & Frame.ICONIFIED) != 0) {
                frame.setExtendedState(state & ~Frame.ICONIFIED);
            }
            frame.toFront();
            frame.requestFocus();
            // Windows 上短暂置顶后再恢复，确保从托盘唤起时能置于其他窗口前方。
            if (WINDOWS && !frame.isAlwaysOnTop()) {
                frame.setAlwaysOnTop(true);
                frame.setAlwaysOnTop(false);
            }
            rebuildMenu();
        });
    }

    /** 仅在菜单内容变化时重建，避免定时刷新导致菜单闪烁。 */
    public void rebuildMenu() {
        if (linuxSni != null && linuxSni.isActive()) {
            linuxSni.rebuildMenu();
            return;
        }
        if (!MAC || trayIcon == null) return;
        List<MenuEntry> entries = menuSupplier.get();
        String sig = menuSignature(entries);
        if (sig.equals(lastMenuSignature)) return;
        lastMenuSignature = sig;
        try {
            trayIcon.setPopupMenu(buildNativeMenu(entries));
        } catch (Exception ignored) {}
    }

    public void dispose() {
        hidePopup();
        if (popupHost != null) {
            popupHost.dispose();
            popupHost = null;
        }
        if (linuxSni != null) {
            linuxSni.dispose();
            linuxSni = null;
        }
        if (trayIcon != null) {
            try {
                SystemTray.getSystemTray().remove(trayIcon);
            } catch (Exception ignored) {}
            trayIcon = null;
        }
        installed = false;
    }

    private PopupMenu buildNativeMenu(List<MenuEntry> entries) {
        PopupMenu menu = new PopupMenu();
        if (entries == null) return menu;
        lastMenuSignature = menuSignature(entries);
        for (MenuEntry entry : entries) {
            if (entry.separator) {
                menu.addSeparator();
            } else {
                MenuItem item = new MenuItem(entry.text);
                item.setEnabled(entry.enabled && !entry.statusOnly);
                if (entry.bold) {
                    Font base = WinUI.FONT != null ? WinUI.FONT : new Font(Font.DIALOG, Font.BOLD, 13);
                    item.setFont(base.deriveFont(Font.BOLD));
                }
                if (!entry.statusOnly && entry.action != null) {
                    Runnable action = entry.action;
                    item.addActionListener(e -> SwingUtilities.invokeLater(action));
                }
                menu.add(item);
            }
        }
        return menu;
    }

    private static String menuSignature(List<MenuEntry> entries) {
        StringBuilder sb = new StringBuilder();
        if (entries != null) {
            for (MenuEntry entry : entries) {
                sb.append(entry.separator ? '-' : entry.statusOnly ? 'S' : entry.enabled ? 'E' : 'D')
                  .append(entry.bold ? 'B' : 'N')
                  .append(':')
                  .append(entry.text)
                  .append('\n');
            }
        }
        return sb.toString();
    }

    private long popupSequence;

    private void showSwingMenu(MouseEvent e) {
        if (!isInstalled()) return;
        hidePopup();
        List<MenuEntry> entries = menuSupplier.get();
        if (entries == null || entries.isEmpty()) return;

        JPopupMenu popup = new JPopupMenu();
        for (MenuEntry entry : entries) {
            if (entry.separator) {
                popup.addSeparator();
            } else if (entry.statusOnly) {
                JMenuItem label = new JMenuItem(entry.text);
                label.setEnabled(false);
                if (WinUI.FONT != null) label.setFont(WinUI.FONT);
                popup.add(label);
            } else {
                JMenuItem item = WinUI.item(entry.text, entry.icon, () -> {
                    hidePopup();
                    if (entry.action != null) {
                        SwingUtilities.invokeLater(entry.action);
                    }
                });
                item.setEnabled(entry.enabled);
                if (entry.bold && WinUI.FONT != null) {
                    item.setFont(WinUI.FONT.deriveFont(Font.BOLD));
                }
                popup.add(item);
            }
        }

        final long seq = ++popupSequence;
        JDialog host = createPopupHost(seq);
        popupHost = host;
        activePopup = popup;

        Point cursor = resolveScreenPoint(e);
        Dimension size = popup.getPreferredSize();
        Point pos = clampToUsableBounds(cursor, size);

        popup.addPopupMenuListener(new PopupMenuListener() {
            @Override public void popupMenuWillBecomeVisible(PopupMenuEvent ev) {}
            @Override public void popupMenuWillBecomeInvisible(PopupMenuEvent ev) {
                closeHostIfActive(popup, host, seq);
            }
            @Override public void popupMenuCanceled(PopupMenuEvent ev) {
                closeHostIfActive(popup, host, seq);
            }
        });

        host.setLocation(pos.x, pos.y);
        host.setSize(1, 1);
        host.setVisible(true);
        host.toFront();
        host.requestFocus();
        // 部分 Linux X11/Wayland 窗口管理器可能会调整新映射窗口位置，按实际坐标补偿偏移。
        int offsetX = 0;
        int offsetY = 0;
        try {
            Point hostLoc = host.getLocationOnScreen();
            offsetX = pos.x - hostLoc.x;
            offsetY = pos.y - hostLoc.y;
        } catch (IllegalComponentStateException ignored) {}
        popup.show(host, offsetX, offsetY);
    }

    private void closeHostIfActive(JPopupMenu popup, JDialog host, long seq) {
        if (popupSequence == seq && activePopup == popup) {
            activePopup = null;
        }
        if (popupHost == host) {
            popupHost = null;
        }
        host.dispose();
    }

    private void hidePopup() {
        popupSequence++;
        if (activePopup != null) {
            JPopupMenu popup = activePopup;
            activePopup = null;
            popup.setVisible(false);
        }
        if (popupHost != null) {
            JDialog host = popupHost;
            popupHost = null;
            host.dispose();
        }
    }

    private JDialog createPopupHost(long seq) {
        JDialog host = new JDialog((Frame) null);
        host.setUndecorated(true);
        host.setType(Window.Type.UTILITY);
        host.setAlwaysOnTop(true);
        host.setFocusableWindowState(true);
        host.setSize(1, 1);
        try {
            GraphicsConfiguration gc = host.getGraphicsConfiguration();
            if (gc != null && gc.getDevice().isWindowTranslucencySupported(
                    GraphicsDevice.WindowTranslucency.TRANSLUCENT)) {
                host.setOpacity(0f);
            }
        } catch (Exception ignored) {}
        host.addWindowFocusListener(new WindowFocusListener() {
            @Override public void windowGainedFocus(WindowEvent e) {}
            @Override public void windowLostFocus(WindowEvent e) {
                if (popupSequence != seq) return;
                Window opposite = e.getOppositeWindow();
                if (opposite != null && opposite.getOwner() == host) return;
                hidePopup();
            }
        });
        return host;
    }

    private static Point resolveScreenPoint(MouseEvent e) {
        // 优先使用事件自身坐标：Ubuntu Wayland 下 MouseInfo 在顶栏托盘区域会返回滞留的旧 X11 指针位置。
        if (e != null) {
            int ex = e.getXOnScreen();
            int ey = e.getYOnScreen();
            if ((ex != 0 || ey != 0) && isInsideAnyScreen(ex, ey)) {
                return new Point(ex, ey);
            }
            Point scaled = tryScaleToScreen(ex, ey);
            if (scaled != null) {
                return scaled;
            }
        }
        try {
            PointerInfo info = MouseInfo.getPointerInfo();
            if (info != null && info.getLocation() != null) {
                return info.getLocation();
            }
        } catch (Exception ignored) {}
        return e == null ? new Point(0, 0) : new Point(e.getXOnScreen(), e.getYOnScreen());
    }

    private static boolean isInsideAnyScreen(int x, int y) {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        for (GraphicsDevice gd : ge.getScreenDevices()) {
            if (gd.getDefaultConfiguration().getBounds().contains(x, y)) {
                return true;
            }
        }
        return false;
    }

    private static Point tryScaleToScreen(int x, int y) {
        if (x == 0 && y == 0) return null;
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        for (GraphicsDevice gd : ge.getScreenDevices()) {
            GraphicsConfiguration gc = gd.getDefaultConfiguration();
            double sx = gc.getDefaultTransform().getScaleX();
            double sy = gc.getDefaultTransform().getScaleY();
            if (sx <= 1.0 && sy <= 1.0) continue;
            int lx = (int) Math.round(x / sx);
            int ly = (int) Math.round(y / sy);
            if (gc.getBounds().contains(lx, ly)) {
                return new Point(lx, ly);
            }
        }
        return null;
    }

    private static Point clampToUsableBounds(Point cursor, Dimension menuSize) {
        GraphicsConfiguration target = findConfiguration(cursor);
        Rectangle bounds = target.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(target);
        int margin = 4;
        int left = bounds.x + insets.left + margin;
        int top = bounds.y + insets.top;
        int right = bounds.x + bounds.width - insets.right - margin;
        int bottom = bounds.y + bounds.height - insets.bottom - margin;

        int x = cursor.x;
        int y = cursor.y;
        if (x + menuSize.width > right) x = right - menuSize.width;
        if (x < left) x = left;
        if (y + menuSize.height > bottom) y = Math.min(cursor.y, bottom) - menuSize.height;
        if (y < top) y = top;
        if (y + menuSize.height > bottom) y = Math.max(top, bottom - menuSize.height);
        return new Point(x, y);
    }

    private static GraphicsConfiguration findConfiguration(Point p) {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        for (GraphicsDevice gd : ge.getScreenDevices()) {
            GraphicsConfiguration gc = gd.getDefaultConfiguration();
            if (gc.getBounds().contains(p)) return gc;
        }
        return ge.getDefaultScreenDevice().getDefaultConfiguration();
    }

    private static Image renderTrayImage(ShellIcon icon, SystemTray tray) {
        Dimension traySize = tray.getTrayIconSize();
        int base = Math.max(16, Math.max(traySize.width, traySize.height));
        if (WINDOWS) {
            // OpenJDK WTrayIconPeer.updateNativeImage 会创建 clipScale(16, scale) 的位图并以默认最近邻模式缩放绘制，
            // 直接按系统托盘实际物理像素渲染矢量图可实现 1:1 无损拷贝，避免缩小锯齿与发虚。
            double scale = 1.0;
            try {
                GraphicsConfiguration gc = GraphicsEnvironment.getLocalGraphicsEnvironment()
                        .getDefaultScreenDevice().getDefaultConfiguration();
                scale = Math.max(gc.getDefaultTransform().getScaleX(), gc.getDefaultTransform().getScaleY());
                if (scale <= 0) scale = 1.0;
            } catch (Exception ignored) {}
            int physSize = Math.max(16, Math.min(128, (int) Math.round(16.0 * scale)));
            return icon.iconImage(physSize);
        }
        if (!MAC) {
            int linuxSize = isGnomeDesktop() ? 16 : Math.min(24, base);
            return icon.iconImage(linuxSize);
        }
        int renderSize = Math.min(128, Math.max(48, base * 2));
        return icon.iconImage(renderSize);
    }

    private static boolean isGnomeDesktop() {
        String desktop = (System.getenv("XDG_CURRENT_DESKTOP") + " " + System.getenv("DESKTOP_SESSION"))
                .toLowerCase(Locale.ROOT);
        return desktop.contains("gnome") || desktop.contains("ubuntu") || desktop.contains("unity");
    }

    private static String truncateTooltip(String tooltip) {
        if (tooltip == null) return "";
        if (tooltip.length() <= MAX_TOOLTIP_LENGTH) return tooltip;
        return tooltip.substring(0, MAX_TOOLTIP_LENGTH - 1) + "…";
    }
}
