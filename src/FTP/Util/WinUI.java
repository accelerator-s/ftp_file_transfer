package FTP.Util;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicGraphicsUtils;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

/** 两端共用的窗口、工具栏和详细信息视图。 */
public final class WinUI {
    public static final Color PAPER = Color.WHITE, BAR = new Color(0xf5f6f7),
    RULE = new Color(0xd9dce0), BLUE = new Color(0x0078d7), LINK = new Color(0x00589f),
    TEXT_COLOR = new Color(0x202020), MUTED = new Color(0x556675),
    SELECT = new Color(0xcce8ff), HOVER = new Color(0xe5f3ff), ERROR = new Color(0xb12517);
    // 延迟到 install() 中初始化，避免类加载过早触发 GraphicsEnvironment 而使 sun.java2d.uiScale 失效。
    public static Font FONT;
    private static double uiScale = 1.0;
    private static double detectedDesktopDpi;
    private static int opticalShiftY;
    private static final Color FIELD_DISABLED_BG = new Color(0xf0f0f0);
    private static final Map<Icon, Icon> DISABLED_ICON_CACHE = new WeakHashMap<>();

    private WinUI() {}

    public static int px(int value) {
        return uiScale == 1.0 ? value : (int) Math.round(value * uiScale);
    }

    public static float fontSize(float value) {
        return uiScale == 1.0 ? value : Math.round(value * uiScale * 2f) / 2f;
    }

    public static int textTopPad(int base) {
        return Math.max(0, base - opticalShiftY);
    }

    public static int textBottomPad(int base) {
        return Math.max(0, base + opticalShiftY);
    }

    /** 递归设置容器及其所有子控件（标签、输入框、浏览按钮等）的启用状态。 */
    public static void setTreeEnabled(Component comp, boolean enabled) {
        if (comp == null) return;
        comp.setEnabled(enabled);
        if (comp instanceof Container) {
            for (Component child : ((Container) comp).getComponents()) {
                setTreeEnabled(child, enabled);
            }
        }
    }

    private static int computeOpticalShiftY(Font font) {
        try {
            java.awt.image.BufferedImage bi = new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = bi.createGraphics();
            FontMetrics fm = g.getFontMetrics(font);
            java.awt.font.GlyphVector gv = font.createGlyphVector(g.getFontRenderContext(), "TLSv1.2 和 123");
            java.awt.geom.Rectangle2D vb = gv.getVisualBounds();
            g.dispose();
            double emCenter = (fm.getAscent() + fm.getDescent()) / 2.0;
            double visualCenter = fm.getAscent() + (vb.getY() + vb.getMaxY()) / 2.0;
            double diff = visualCenter - emCenter;
            return Math.max(-2, Math.min(3, (int) Math.round(diff)));
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static Font chooseFont(int size) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String[] candidates;
        if (os.startsWith("linux")) {
            // Linux FreeType 下优先选用纯矢量 OpenType/CFF 字体，避免 Windows 字体内嵌点阵与 ClearType 指令发虚。
            candidates = new String[] {"Noto Sans CJK SC", "Source Han Sans SC", "Noto Sans SC",
                                       "Microsoft YaHei UI", "Microsoft YaHei", "WenQuanYi Micro Hei", Font.DIALOG};
        } else if (os.contains("mac")) {
            candidates = new String[] {"PingFang SC", "Hiragino Sans GB", "Noto Sans CJK SC", Font.DIALOG};
        } else {
            candidates = new String[] {"Microsoft YaHei UI", "Microsoft YaHei", "Noto Sans CJK SC",
                                       "WenQuanYi Micro Hei", Font.DIALOG};
        }
        for (String face : candidates) {
            Font f = new Font(face, Font.PLAIN, size);
            if (face.equalsIgnoreCase(f.getFamily(Locale.ENGLISH)) && f.canDisplay('中')) return f;
        }
        return new Font(Font.DIALOG, Font.PLAIN, size);
    }

    private static void configureUiScale() {
        String os = System.getProperty("os.name", "");
        if (!os.startsWith("Linux")) return;
        String xrdb = runCommandFirstOutput("xrdb", "-query");
        if (System.getProperty("awt.useSystemAAFontSettings") == null) {
            String aa = resolveLinuxAaSetting(xrdb);
            System.setProperty("awt.useSystemAAFontSettings", aa);
        }
        if (System.getProperty("sun.java2d.uiScale") != null) return;
        if ("false".equalsIgnoreCase(System.getProperty("sun.java2d.uiScale.enabled"))) return;
        String gdk = System.getenv("GDK_SCALE");
        if (gdk != null && !gdk.trim().isEmpty()) return;
        if (GraphicsEnvironment.isHeadless()) return;
        double dpi = readLinuxDpi(xrdb);
        if (dpi <= 0) return;
        detectedDesktopDpi = dpi;
        // Linux X11 下 OpenJDK 的 sun.java2d.uiScale 仅支持整数倍，小数部分交由 residualScale 补偿。
        int intScale = (int) Math.floor(dpi / 96.0 + 0.01);
        if (intScale >= 2 && intScale <= 4) {
            System.setProperty("sun.java2d.uiScale", Integer.toString(intScale));
        }
    }

    private static String resolveLinuxAaSetting(String xrdb) {
        for (String line : xrdb.split("\\r?\\n")) {
            String lower = line.toLowerCase(Locale.ROOT).trim();
            if (lower.startsWith("xft.rgba:")) {
                String val = lower.substring(lower.indexOf(':') + 1).trim();
                if ("rgb".equals(val)) return "lcd_hrgb";
                if ("bgr".equals(val)) return "lcd_hbgr";
                if ("vrgb".equals(val)) return "lcd_vrgb";
                if ("vbgr".equals(val)) return "lcd_vbgr";
            }
        }
        return "lcd_hrgb";
    }

    private static double readLinuxDpi(String xrdb) {
        double dpi = parseXrdbDpi(xrdb);
        if (dpi > 0) return dpi;
        double gnomeScale = readGnomeScale();
        if (gnomeScale > 0) return gnomeScale * 96.0;
        return 0;
    }

    private static String runCommandFirstOutput(String... cmd) {
        Process p = null;
        try {
            p = new ProcessBuilder(cmd).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    out.append(line).append('\n');
                }
            }
            if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroyForcibly();
            return out.toString();
        } catch (Exception ignored) {
            if (p != null) p.destroyForcibly();
            return "";
        }
    }

    private static double parseXrdbDpi(String output) {
        for (String line : output.split("\\r?\\n")) {
            if (line.toLowerCase(Locale.ROOT).startsWith("xft.dpi:")) {
                try {
                    double dpi = Double.parseDouble(line.substring(line.indexOf(':') + 1).trim());
                    if (dpi >= 72 && dpi <= 480) return dpi;
                } catch (NumberFormatException ignored) {}
            }
        }
        return 0;
    }

    private static double readGnomeScale() {
        double factor = 1.0;
        boolean found = false;
        String scaling = runCommandFirstOutput("gsettings", "get", "org.gnome.desktop.interface", "scaling-factor").trim();
        if (!scaling.isEmpty()) {
            String[] parts = scaling.split("\\s+");
            try {
                int v = Integer.parseInt(parts[parts.length - 1]);
                if (v >= 1 && v <= 4) {
                    factor *= v;
                    found = true;
                }
            } catch (NumberFormatException ignored) {}
        }
        String textScaling = runCommandFirstOutput("gsettings", "get", "org.gnome.desktop.interface", "text-scaling-factor").trim();
        if (!textScaling.isEmpty()) {
            try {
                double v = Double.parseDouble(textScaling);
                if (v >= 0.75 && v <= 3.0) {
                    factor *= v;
                    found = true;
                }
            } catch (NumberFormatException ignored) {}
        }
        return found ? factor : 0;
    }

    private static double computeResidualScale() {
        if ("false".equalsIgnoreCase(System.getProperty("sun.java2d.uiScale.enabled"))) return 1.0;
        double transformScale = 1.0;
        try {
            GraphicsConfiguration gc = GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getDefaultScreenDevice().getDefaultConfiguration();
            transformScale = Math.max(gc.getDefaultTransform().getScaleX(), gc.getDefaultTransform().getScaleY());
            if (transformScale <= 0) transformScale = 1.0;
        } catch (Exception ignored) {}

        double desktopDpi = detectedDesktopDpi;
        if (desktopDpi <= 0) {
            try {
                Object xft = Toolkit.getDefaultToolkit().getDesktopProperty("gnome.Xft/DPI");
                if (xft instanceof Number && ((Number) xft).doubleValue() > 0) {
                    desktopDpi = ((Number) xft).doubleValue() / 1024.0;
                }
            } catch (Exception ignored) {}
        }
        if (desktopDpi <= 0) {
            try {
                desktopDpi = Toolkit.getDefaultToolkit().getScreenResolution();
            } catch (Exception ignored) {}
        }
        double desktopScale = desktopDpi > 0 ? desktopDpi / 96.0 : 1.0;
        double ratio = desktopScale / transformScale;
        // Java2D 原生缩放已覆盖当前 DPI（如 Windows Java 9+ 或 Linux sun.java2d.uiScale）时不再叠加缩放。
        if (ratio < 1.15) return 1.0;
        return Math.min(ratio, 3.0);
    }

    public static void launch(Runnable createWindow) {
        preloadAppClasses();
        configureUiScale();
        SwingUtilities.invokeLater(() -> { install(); createWindow.run(); });
    }

    /**
     * 启动时将当前 JAR 中的全部 FTP.* 字节码预加载到 JVM（不触发静态初始化），
     * 避免程序运行或最小化到托盘期间重新打包覆盖 JAR 引发 NoClassDefFoundError。
     */
    private static void preloadAppClasses() {
        try {
            java.net.URL loc = WinUI.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc == null) return;
            File source = new File(loc.toURI());
            if (!source.isFile() || !source.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) return;
            ClassLoader cl = WinUI.class.getClassLoader();
            try (java.util.jar.JarFile jar = new java.util.jar.JarFile(source)) {
                Enumeration<java.util.jar.JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();
                    if (!name.startsWith("FTP/") || !name.endsWith(".class") || name.equals("module-info.class")) {
                        continue;
                    }
                    String className = name.substring(0, name.length() - 6).replace('/', '.');
                    try {
                        Class.forName(className, false, cl);
                    } catch (Throwable ignored) {
                        // 个别辅助类或可选依赖异常不影响主流程
                    }
                }
            }
        } catch (Throwable ignored) {
            // 非 JAR 运行方式或读取失败时跳过
        }
    }

    private static void install() {
        JComponent.setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        try {
            // Windows 也复用自定义 MetalLookAndFeel + WinTheme：统一与 Ubuntu 一致的扁平控件样式，
            // 并确保所有控件（包括 JLabel/JMenuItem 等）在 HiDPI 下通过 getDisabledIcon 保持逻辑尺寸不溢出。
            UIManager.setLookAndFeel(new javax.swing.plaf.metal.MetalLookAndFeel() {
                @Override public Icon getDisabledIcon(JComponent component, Icon icon) {
                    Icon disabled = getCachedDisabledIcon(icon);
                    return disabled != null ? disabled : super.getDisabledIcon(component, icon);
                }
                @Override public Icon getDisabledSelectedIcon(JComponent component, Icon icon) {
                    Icon disabled = getCachedDisabledIcon(icon);
                    return disabled != null ? disabled : super.getDisabledSelectedIcon(component, icon);
                }
            });
        } catch (Exception ignored) { /* 保留当前外观 */ }
        uiScale = computeResidualScale();
        FONT = chooseFont(Math.max(12, px(13)));
        opticalShiftY = computeOpticalShiftY(FONT);
        // 顶层窗口始终由操作系统装饰，LookAndFeel 只负责窗口内部。
        JFrame.setDefaultLookAndFeelDecorated(false);
        JDialog.setDefaultLookAndFeelDecorated(false);
        LinuxImeBridge.install();
        UIManager.getDefaults().setDefaultLocale(Locale.SIMPLIFIED_CHINESE);
        UIManager.put("swing.boldMetal", false);
        FontUIResource fontResource = new FontUIResource(FONT);
        for (Object k : new ArrayList<>(UIManager.getDefaults().keySet())) {
            if (k.toString().endsWith(".font")) UIManager.put(k, fontResource);
        }
        UIManager.put("OptionPane.font", fontResource);
        UIManager.put("OptionPane.messageFont", fontResource);
        UIManager.put("OptionPane.buttonFont", fontResource);
        if (!UIManager.getLookAndFeel().getName().toLowerCase(Locale.ROOT).contains("windows")) {
            WinTheme.install();
        }
        UIManager.put("Panel.background", BAR);
        UIManager.put("Label.foreground", TEXT_COLOR);
        UIManager.put("OptionPane.okButtonText", "确定");
        UIManager.put("OptionPane.cancelButtonText", "取消");
        UIManager.put("OptionPane.yesButtonText", "是");
        UIManager.put("OptionPane.noButtonText", "否");
        UIManager.put("OptionPane.background", BAR);
        UIManager.put("OptionPane.messageForeground", TEXT_COLOR);
        UIManager.put("OptionPane.border", new EmptyBorder(px(14), px(18), px(14), px(18)));
        UIManager.put("OptionPane.buttonAreaBorder", new EmptyBorder(px(14), 0, 0, 0));
        UIManager.put("OptionPane.buttonPadding", px(8));
        UIManager.put("OptionPane.sameSizeButtons", Boolean.TRUE);
        UIManager.put("Tree.selectionBackground", SELECT);
        UIManager.put("Tree.selectionForeground", TEXT_COLOR);
        UIManager.put("Tree.selectionBorderColor", SELECT);
        UIManager.put("ComboBox.disabledForeground", MUTED);
        UIManager.put("Tree.paintLines", false);
        int treeIconSize = px(11);
        UIManager.put("Tree.collapsedIcon", ShellIcon.NEXT.icon(treeIconSize));
        UIManager.put("Tree.expandedIcon", new Icon() {
            public int getIconWidth() {
                return treeIconSize;
            }
            public int getIconHeight() {
                return treeIconSize;
            }
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D ctx = (Graphics2D)g.create();
                double half = treeIconSize / 2.0;
                ctx.rotate(Math.PI / 2, x + half, y + half);
                UIManager.getIcon("Tree.collapsedIcon").paintIcon(c, ctx, x, y);
                ctx.dispose();
            }
        });
        UIManager.put("Tree.lineType", "None");
    }

    /** 非 Windows 平台上为弹窗及标准按钮提供扁平的 Windows 10 风格。 */
    public static class WinButtonUI extends BasicButtonUI {
        private static final Color NORMAL_BG = new Color(0xe1e1e1);
        private static final Color NORMAL_BORDER = new Color(0xadadad);
        private static final Color PRESSED_BORDER = new Color(0x005499);
        private static final Color DISABLED_BG = new Color(0xf0f0f0);
        private static final Color DISABLED_TEXT = new Color(0x8c8c8c);

        public static ComponentUI createUI(JComponent c) {
            return new WinButtonUI();
        }

        @Override
        protected void installDefaults(AbstractButton b) {
            super.installDefaults(b);
            LookAndFeel.installProperty(b, "opaque", Boolean.FALSE);
            b.setRolloverEnabled(true);
            b.setFocusPainted(false);
            if (b.getBorder() == null || b.getBorder() instanceof UIResource) {
                b.setBorder(new BorderUIResource.EmptyBorderUIResource(px(4), px(14), px(4), px(14)));
            }
            if (b.isContentAreaFilled()) {
                handCursor(b);
            }
        }

        @Override
        public void paint(Graphics g, JComponent c) {
            AbstractButton b = (AbstractButton) c;
            if (b.isContentAreaFilled()) {
                ButtonModel m = b.getModel();
                boolean isDefault = b instanceof JButton && ((JButton) b).isDefaultButton();
                boolean hover = b.isEnabled() && m.isRollover();
                boolean pressed = b.isEnabled() && m.isArmed() && m.isPressed();
                Color bg = !b.isEnabled() ? DISABLED_BG : pressed ? SELECT : hover ? HOVER : NORMAL_BG;
                Color border = !b.isEnabled() ? RULE : pressed ? PRESSED_BORDER : (hover || isDefault) ? BLUE : NORMAL_BORDER;
                int w = c.getWidth(), h = c.getHeight();
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(bg);
                g2.fillRect(0, 0, w, h);
                drawFrame(g2, border, 0, 0, w, h);
                if (b.isEnabled() && isDefault && !pressed && !hover && w > 4 && h > 4) {
                    drawFrame(g2, BLUE, 1, 1, w - 2, h - 2);
                }
                g2.dispose();
            }
            super.paint(g, c);
        }

        private static void drawFrame(Graphics2D g, Color color, int x, int y, int w, int h) {
            g.setColor(color);
            g.fillRect(x, y, w, 1);
            g.fillRect(x, y + h - 1, w, 1);
            g.fillRect(x, y, 1, h);
            g.fillRect(x + w - 1, y, 1, h);
        }

        @Override
        protected void paintButtonPressed(Graphics g, AbstractButton b) {
            // 按下状态已在 paint() 中绘制，避免 BasicButtonUI 叠加默认效果。
        }

        @Override
        protected void paintText(Graphics g, AbstractButton b, Rectangle textRect, String text) {
            if (b.isContentAreaFilled() && !b.isEnabled()) {
                g.setColor(DISABLED_TEXT);
                FontMetrics fm = g.getFontMetrics(b.getFont());
                int x = textRect.x + getTextShiftOffset();
                int y = textRect.y + fm.getAscent() + getTextShiftOffset();
                BasicGraphicsUtils.drawStringUnderlineCharAt(g, text, b.getDisplayedMnemonicIndex(), x, y);
                return;
            }
            super.paintText(g, b, textRect, text);
        }

        @Override
        public Dimension getPreferredSize(JComponent c) {
            Dimension d = super.getPreferredSize(c);
            if (d != null && c instanceof JButton && ((JButton) c).isContentAreaFilled()
                    && SwingUtilities.getAncestorOfClass(JOptionPane.class, c) != null) {
                d.width = Math.max(d.width, px(78));
                d.height = Math.max(d.height, px(26));
            }
            return d;
        }
    }

    public static void window(JFrame f, ShellIcon icon, int width, int height, int minWidth) {
        f.setUndecorated(false);
        f.getRootPane().setWindowDecorationStyle(JRootPane.NONE);
        f.setResizable(true);
        f.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        f.setIconImages(windowIcons(icon));
        bindWindowMemory(f, f.getClass().getName(), px(width), px(height), px(minWidth), px(530));
    }

    /** 跨平台记忆并恢复窗口大小、位置与最大化状态（使用 Java Preferences 持久化）。 */
    public static void bindWindowMemory(JFrame f, String prefKey, int defaultW, int defaultH, int minW, int minH) {
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int effMinW = Math.min(screen.width, minW);
        int effMinH = Math.min(screen.height, minH);
        f.setMinimumSize(new Dimension(effMinW, effMinH));

        Preferences prefs = Preferences.userNodeForPackage(WinUI.class);
        String prefix = "win." + prefKey.replaceAll("[^A-Za-z0-9._-]", "_") + ".";
        int savedW = prefs.getInt(prefix + "w", -1);
        int savedH = prefs.getInt(prefix + "h", -1);
        boolean hasPos = prefs.getBoolean(prefix + "hasPos", false);
        int savedX = prefs.getInt(prefix + "x", 0);
        int savedY = prefs.getInt(prefix + "y", 0);
        boolean savedMax = prefs.getBoolean(prefix + "max", false);

        int w = (savedW > 0 ? savedW : defaultW);
        int h = (savedH > 0 ? savedH : Math.min(screen.height - px(30), defaultH));
        w = Math.max(effMinW, Math.min(screen.width, w));
        h = Math.max(effMinH, Math.min(screen.height, h));
        f.setSize(w, h);

        boolean placed = false;
        if (hasPos) {
            Rectangle titleProbe = new Rectangle(savedX, savedY, Math.min(w, px(120)), px(40));
            if (isRectVisibleOnAnyScreen(titleProbe)) {
                f.setLocation(savedX, savedY);
                placed = true;
            }
        }
        if (!placed) {
            f.setLocationRelativeTo(null);
        }
        if (savedMax) {
            f.setExtendedState(f.getExtendedState() | Frame.MAXIMIZED_BOTH);
        }

        final Rectangle normalBounds = new Rectangle(f.getBounds());
        final Runnable saveNow = () -> {
            try {
                boolean isMax = (f.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0;
                if (!isMax && (f.getExtendedState() & Frame.ICONIFIED) == 0
                        && f.getWidth() >= effMinW && f.getHeight() >= effMinH) {
                    normalBounds.setBounds(f.getBounds());
                }
                if (normalBounds.width >= 100 && normalBounds.height >= 100) {
                    prefs.putInt(prefix + "w", normalBounds.width);
                    prefs.putInt(prefix + "h", normalBounds.height);
                    prefs.putInt(prefix + "x", normalBounds.x);
                    prefs.putInt(prefix + "y", normalBounds.y);
                    prefs.putBoolean(prefix + "hasPos", true);
                }
                prefs.putBoolean(prefix + "max", isMax);
                prefs.flush();
            } catch (Exception ignored) {}
        };
        final javax.swing.Timer debounce = new javax.swing.Timer(300, e -> saveNow.run());
        debounce.setRepeats(false);

        f.addComponentListener(new ComponentAdapter() {
            private void capture() {
                if (!f.isShowing()) return;
                int st = f.getExtendedState();
                if ((st & Frame.MAXIMIZED_BOTH) == 0 && (st & Frame.ICONIFIED) == 0
                        && f.getWidth() >= effMinW && f.getHeight() >= effMinH) {
                    normalBounds.setBounds(f.getBounds());
                }
                debounce.restart();
            }
            @Override public void componentResized(ComponentEvent e) { capture(); }
            @Override public void componentMoved(ComponentEvent e) { capture(); }
        });
        f.addWindowStateListener(e -> debounce.restart());
        f.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                debounce.stop();
                saveNow.run();
            }
            @Override public void windowClosed(WindowEvent e) {
                debounce.stop();
                saveNow.run();
            }
        });
    }

    private static boolean isRectVisibleOnAnyScreen(Rectangle probe) {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            for (GraphicsDevice gd : ge.getScreenDevices()) {
                Rectangle bounds = gd.getDefaultConfiguration().getBounds();
                if (bounds.intersects(probe)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static JPanel panel(LayoutManager layout, Color c) {
        JPanel p = new JPanel(layout);
        p.setOpaque(c != null);
        if (c != null) p.setBackground(c);
        return p;
    }

    public static JPanel row(Component... items) {
        JPanel p = panel(new FlowLayout(FlowLayout.LEFT, 0, 0), null);
        for (Component item : items) p.add(item);
        return p;
    }

    public static JPanel stack(Component... items) {
        JPanel p = panel(new BorderLayout(), null);
        JPanel inner = panel(new GridLayout(0, 1), null);
        for (Component item : items) inner.add(item);
        p.add(inner, BorderLayout.NORTH);
        return p;
    }

    public static JLabel label(String text, ShellIcon icon, int size) {
        JLabel l = new JLabel(text, icon == null ? null : icon.icon(px(size)), SwingConstants.LEFT);
        l.setIconTextGap(px(7));
        return l;
    }

    public static <T extends JComponent> T pad(T c, int v, int h) {
        c.setBorder(new EmptyBorder(px(v), px(h), px(v), px(h)));
        return c;
    }

    private static Cursor cachedNoDropCursor;
    private static Cursor cachedMoveDragCursor;
    private static Cursor cachedCopyDragCursor;

    /** 跨平台抗锯齿矢量“禁止”光标，避免 JDK 默认 DragSource XOR 位图在高分屏下出现白色噪点。 */
    public static Cursor noDropCursor() {
        if (cachedNoDropCursor != null) return cachedNoDropCursor;
        cachedNoDropCursor = buildVectorCursor("ftp-no-drop", 28, (g, s) -> {
            double c = s / 2.0;
            double r = s * 0.34;
            g.setColor(Color.WHITE);
            g.fill(new java.awt.geom.Ellipse2D.Double(c - r - 1.5, c - r - 1.5, (r + 1.5) * 2, (r + 1.5) * 2));
            g.setColor(new Color(0xdc2626));
            g.setStroke(new BasicStroke((float) Math.max(2.0, s * 0.11), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new java.awt.geom.Ellipse2D.Double(c - r, c - r, r * 2, r * 2));
            double off = r * 0.68;
            g.draw(new java.awt.geom.Line2D.Double(c - off, c - off, c + off, c + off));
        }, 0.5, 0.5, Cursor.DEFAULT_CURSOR);
        return cachedNoDropCursor;
    }

    /** 跨平台抗锯齿矢量拖拽光标（移动 / 复制），避免 JDK 默认 XOR 位图在 Windows 下发白起噪点。 */
    public static Cursor dragCursor(boolean copy) {
        if (copy && cachedCopyDragCursor != null) return cachedCopyDragCursor;
        if (!copy && cachedMoveDragCursor != null) return cachedMoveDragCursor;
        Cursor cur = buildVectorCursor(copy ? "ftp-drag-copy" : "ftp-drag-move", 32, (g, s) -> {
            java.awt.geom.Path2D arrow = new java.awt.geom.Path2D.Double();
            arrow.moveTo(s * 0.16, s * 0.08);
            arrow.lineTo(s * 0.16, s * 0.64);
            arrow.lineTo(s * 0.31, s * 0.50);
            arrow.lineTo(s * 0.41, s * 0.72);
            arrow.lineTo(s * 0.49, s * 0.68);
            arrow.lineTo(s * 0.39, s * 0.47);
            arrow.lineTo(s * 0.58, s * 0.47);
            arrow.closePath();
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke((float) Math.max(2.2, s * 0.10), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(arrow);
            g.setColor(new Color(0x1f2937));
            g.fill(arrow);

            // 右下角清晰矢量徽章：复制为绿色加号圆，移动为蓝色小文件角标
            double bx = s * 0.68, by = s * 0.68, br = s * 0.21;
            g.setColor(Color.WHITE);
            g.fill(new java.awt.geom.Ellipse2D.Double(bx - br - 1.2, by - br - 1.2, (br + 1.2) * 2, (br + 1.2) * 2));
            g.setColor(copy ? new Color(0x16a34a) : BLUE);
            g.fill(new java.awt.geom.Ellipse2D.Double(bx - br, by - br, br * 2, br * 2));
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke((float) Math.max(1.5, s * 0.068), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (copy) {
                double d = br * 0.52;
                g.draw(new java.awt.geom.Line2D.Double(bx - d, by, bx + d, by));
                g.draw(new java.awt.geom.Line2D.Double(bx, by - d, bx, by + d));
            } else {
                double d = br * 0.48;
                g.draw(new java.awt.geom.Line2D.Double(bx - d, by, bx + d, by));
                g.draw(new java.awt.geom.Line2D.Double(bx + d * 0.2, by - d * 0.72, bx + d, by));
                g.draw(new java.awt.geom.Line2D.Double(bx + d * 0.2, by + d * 0.72, bx + d, by));
            }
        }, 0.16, 0.08, copy ? Cursor.HAND_CURSOR : Cursor.MOVE_CURSOR);
        if (copy) cachedCopyDragCursor = cur;
        else cachedMoveDragCursor = cur;
        return cur;
    }

    @FunctionalInterface
    private interface CursorPainter {
        void paint(Graphics2D g, int size);
    }

    private static Cursor buildVectorCursor(String name, int preferredSize, CursorPainter painter,
                                            double hotXRatio, double hotYRatio, int fallbackType) {
        try {
            Toolkit tk = Toolkit.getDefaultToolkit();
            Dimension best = tk.getBestCursorSize(preferredSize, preferredSize);
            if (best.width <= 0 || best.height <= 0) {
                return Cursor.getPredefinedCursor(fallbackType);
            }
            int cw = best.width;
            int ch = best.height;
            int s = Math.min(cw, ch);
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(
                    cw, ch, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            painter.paint(g, s);
            g.dispose();
            int hx = Math.max(0, Math.min(cw - 1, (int) Math.round(s * hotXRatio)));
            int hy = Math.max(0, Math.min(ch - 1, (int) Math.round(s * hotYRatio)));
            return tk.createCustomCursor(img, new Point(hx, hy), name);
        } catch (Exception ignored) {
            return Cursor.getPredefinedCursor(fallbackType);
        }
    }

    /** 为可点击控件统一绑定手型指针，并在禁用时自动恢复默认指针。 */
    public static void handCursor(Component c) {
        if (c == null) return;
        Runnable sync = () -> c.setCursor(Cursor.getPredefinedCursor(
                c.isEnabled() ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
        sync.run();
        if (Boolean.TRUE.equals(((c instanceof JComponent)
                ? ((JComponent) c).getClientProperty("winui.handCursorBound") : Boolean.FALSE))) {
            return;
        }
        if (c instanceof JComponent) {
            ((JComponent) c).putClientProperty("winui.handCursorBound", Boolean.TRUE);
        }
        c.addPropertyChangeListener("enabled", e -> sync.run());
    }

    public static int hoverRow(JComponent c) {
        Object v = c.getClientProperty("winui.hoverRow");
        return v instanceof Integer ? (Integer) v : -1;
    }

    /** 为树视图添加悬停行高亮和节点手型指针。 */
    public static void interactiveTree(JTree tree) {
        MouseAdapter listener = new MouseAdapter() {
            private void update(MouseEvent e) {
                int row = e == null ? -1 : tree.getRowForLocation(e.getX(), e.getY());
                // 展开箭头在节点渲染区域外，按当前缩放和节点缩进计算命中范围。
                if (row < 0 && e != null) {
                    int near = tree.getClosestRowForLocation(e.getX(), e.getY());
                    Rectangle bounds = near < 0 ? null : tree.getRowBounds(near);
                    if (bounds != null && e.getY() >= bounds.y && e.getY() < bounds.y + bounds.height
                            && e.getX() >= bounds.x - px(20) && e.getX() < bounds.x
                            && !tree.getModel().isLeaf(tree.getPathForRow(near).getLastPathComponent())) {
                        row = near;
                    }
                }
                int old = hoverRow(tree);
                if (row != old) {
                    tree.putClientProperty("winui.hoverRow", row);
                    if (old >= 0) {
                        Rectangle r = tree.getRowBounds(old);
                        if (r != null) tree.repaint(0, r.y, tree.getWidth(), r.height);
                    }
                    if (row >= 0) {
                        Rectangle r = tree.getRowBounds(row);
                        if (r != null) tree.repaint(0, r.y, tree.getWidth(), r.height);
                    }
                }
                tree.setCursor(Cursor.getPredefinedCursor(row >= 0 && tree.isEnabled()
                        ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            }
            @Override public void mouseMoved(MouseEvent e) { update(e); }
            @Override public void mouseExited(MouseEvent e) { update(null); }
        };
        tree.addMouseMotionListener(listener);
        tree.addMouseListener(listener);
    }

    public static <T extends JTextField> T field(T c) {
        c.enableInputMethods(!(c instanceof JPasswordField));
        Runnable syncEnabled = () -> {
            boolean en = c.isEnabled();
            c.setBackground(en ? PAPER : FIELD_DISABLED_BG);
            c.setCursor(Cursor.getPredefinedCursor(en ? Cursor.TEXT_CURSOR : Cursor.DEFAULT_CURSOR));
        };
        syncEnabled.run();
        c.addPropertyChangeListener("enabled", e -> syncEnabled.run());
        if (UIManager.getLookAndFeel().getName().toLowerCase(Locale.ROOT).contains("windows")) {
            int top = textTopPad(px(2));
            int bottom = textBottomPad(px(2));
            c.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0xababab)),
                    new EmptyBorder(top, px(6), bottom, px(6))));
            c.addFocusListener(new FocusAdapter() {
                private final javax.swing.border.Border normal = c.getBorder();
                public void focusGained(FocusEvent e) {
                    if (c.isEnabled()) {
                        c.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(BLUE),
                                new EmptyBorder(top, px(6), bottom, px(6))));
                    }
                }
                public void focusLost(FocusEvent e) {
                    c.setBorder(normal);
                }
            });
        }
        return c;
    }

    /** 保留逻辑尺寸并用高分屏灰度位图绘制禁用图标，避免 2x 下禁用图标放大一倍。 */
    public static Icon createDisabledIcon(Icon ic) {
        if (!(ic instanceof ImageIcon)) return null;
        ImageIcon src = (ImageIcon) ic;
        int lw = src.getIconWidth();
        int lh = src.getIconHeight();
        Image raw = src.getImage();
        if (lw <= 0 || lh <= 0 || raw == null) return null;
        Image gray = GrayFilter.createDisabledImage(raw);
        return new ImageIcon(gray) {
            @Override public int getIconWidth() {
                return lw;
            }
            @Override public int getIconHeight() {
                return lh;
            }
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.drawImage(gray, x, y, lw, lh, c);
                g2.dispose();
            }
        };
    }

    /** 缓存缩放安全的禁用图标，供 LookAndFeel 与按钮/菜单项复用。 */
    public static Icon getCachedDisabledIcon(Icon ic) {
        if (!(ic instanceof ImageIcon)) return null;
        synchronized (DISABLED_ICON_CACHE) {
            Icon cached = DISABLED_ICON_CACHE.get(ic);
            if (cached != null) return cached;
            Icon created = createDisabledIcon(ic);
            if (created != null) {
                DISABLED_ICON_CACHE.put(ic, created);
            }
            return created;
        }
    }

    public static JButton button(String text, ShellIcon icon, int size, Runnable action) {
        JButton b = new JButton(text, icon == null ? null : icon.icon(px(size))) {
            @Override public Icon getDisabledIcon() {
                Icon cur = getIcon();
                if (cur == null) return null;
                Icon disabled = getCachedDisabledIcon(cur);
                return disabled != null ? disabled : super.getDisabledIcon();
            }

            @Override protected void paintComponent(Graphics g) {
                if (isEnabled() && (getModel().isRollover() || getModel().isPressed() || isSelected())) {
                    g.setColor(getModel().isPressed() || isSelected() ? SELECT : HOVER);
                    g.fillRect(0, 0, getWidth(), getHeight());
                    g.setColor(new Color(0x99cbea));
                    g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
                }
                super.paintComponent(g);
            }
        };
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setFocusPainted(false);
        b.setRolloverEnabled(true);
        b.setForeground(TEXT_COLOR);
        b.setIconTextGap(px(6));
        b.setBorder(new EmptyBorder(px(4), px(8), px(4), px(8)));
        handCursor(b);
        b.addActionListener(e -> {
            ButtonModel m = b.getModel();
            m.setRollover(false);
            m.setArmed(false);
            m.setPressed(false);
            b.repaint();
            action.run();
        });
        if (size >= 28) {
            b.setHorizontalTextPosition(SwingConstants.CENTER);
            b.setVerticalTextPosition(SwingConstants.BOTTOM);
        }
        return b;
    }

    public static JButton tool(String tip, ShellIcon icon, Runnable action) {
        JButton b = button("", icon, 18, action);
        b.setToolTipText(tip);
        b.getAccessibleContext().setAccessibleName(tip);
        return pad(b, 5, 6);
    }

    public static JMenuItem item(String text, ShellIcon icon, Runnable action) {
        JMenuItem i = new JMenuItem(text, icon == null ? null : icon.icon(px(16))) {
            @Override public Icon getDisabledIcon() {
                Icon cur = getIcon();
                if (cur == null) return null;
                Icon disabled = getCachedDisabledIcon(cur);
                return disabled != null ? disabled : super.getDisabledIcon();
            }
        };
        handCursor(i);
        i.addActionListener(e -> action.run());
        return i;
    }

    public static void shortcut(JComponent c, String key, Runnable run) {
        c.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key), key);
        c.getActionMap().put(key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                run.run();
            }
        });
    }

    public static JScrollPane scroll(Component c) {
        JScrollPane s = new JScrollPane(c);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.getViewport().setBackground(PAPER);
        s.setMinimumSize(new Dimension(px(60), px(55)));
        s.getVerticalScrollBar().setUnitIncrement(px(24));
        return s;
    }

    /** 宽度始终贴合视口的滚动面板，避免长路径输入框撑出水平滚动条并截断右侧按钮。 */
    public static JScrollPane scrollFitWidth(Component c) {
        JPanel wrap = new FitWidthPanel(new BorderLayout(), PAPER);
        wrap.add(c, BorderLayout.NORTH);
        JScrollPane s = scroll(wrap);
        s.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        s.getViewport().setBackground(PAPER);
        return s;
    }

    private static final class FitWidthPanel extends JPanel implements Scrollable {
        FitWidthPanel(LayoutManager layout, Color bg) {
            super(layout);
            setOpaque(bg != null);
            if (bg != null) setBackground(bg);
        }

        @Override public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return px(24);
        }

        @Override public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return orientation == SwingConstants.VERTICAL
                    ? Math.max(px(48), visibleRect.height - px(24))
                    : visibleRect.width;
        }

        @Override public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    public static JSplitPane split(int direction, Component a, Component b, int offset, double weight) {
        JSplitPane p = new JSplitPane(direction, a, b);
        p.setBorder(null);
        p.setContinuousLayout(true);
        p.setResizeWeight(weight);
        p.setDividerSize(Math.max(4, px(4)));
        p.setDividerLocation(offset);
        p.setBackground(RULE);
        return p;
    }

    private static final class ReadOnlyTableModel extends DefaultTableModel {
        ReadOnlyTableModel(String... headers) {
            super(headers, 0);
        }

        @Override public boolean isCellEditable(int r, int c) {
            return false;
        }

        @SuppressWarnings("unchecked")
        void replaceAll(java.util.List<? extends Object[]> rows) {
            dataVector.clear();
            if (rows != null) {
                for (Object[] row : rows) {
                    Vector<Object> v = new Vector<>(row.length);
                    Collections.addAll(v, row);
                    dataVector.add(v);
                }
            }
            fireTableDataChanged();
        }
    }

    public static DefaultTableModel model(String... headers) {
        return new ReadOnlyTableModel(headers);
    }

    /** 原子替换表格数据并触发单次 fireTableDataChanged，避免循环 addRow 与 RowSorter 失步产生警告。 */
    public static void replaceRows(DefaultTableModel model, java.util.List<? extends Object[]> rows) {
        if (model instanceof ReadOnlyTableModel) {
            ((ReadOnlyTableModel) model).replaceAll(rows);
            return;
        }
        model.setRowCount(0);
        if (rows != null) {
            for (Object[] row : rows) model.addRow(row);
        }
    }

    public static JTable table(TableModel model, int... widths) {
        JTable t = new JTable(model) {
            private int addedRow = -1;

            @Override protected void processMouseEvent(MouseEvent e) {
                // Swing 多选表默认只能拖动已选行。在 UI 判断拖动手势前选中新按下的行。
                if (e.getID() == MouseEvent.MOUSE_PRESSED) {
                    addedRow = -1;
                    if (getDragEnabled() && isEnabled() && SwingUtilities.isLeftMouseButton(e)
                            && !e.isShiftDown() && !e.isPopupTrigger()) {
                        int row = rowAtPoint(e.getPoint());
                        if (row >= 0 && !isRowSelected(row)) {
                            if (e.isControlDown() || e.isMetaDown()) {
                                addedRow = row;
                                addRowSelectionInterval(row, row);
                            } else setRowSelectionInterval(row, row);
                        }
                    }
                }
                super.processMouseEvent(e);
                if (e.getID() == MouseEvent.MOUSE_RELEASED) addedRow = -1;
            }

            @Override public void changeSelection(int row, int column, boolean toggle, boolean extend) {
                // Ctrl/Cmd 点选已在按下时处理，松开时不能再反选一次。
                if (row == addedRow && toggle && !extend && isRowSelected(row)) return;
                super.changeSelection(row, column, toggle, extend);
            }
        };
        t.setShowGrid(false);
        t.setFillsViewportHeight(true);
        t.setBackground(PAPER);
        t.setRowHeight(px(27));
        t.setIntercellSpacing(new Dimension(0, 0));
        t.setForeground(TEXT_COLOR);
        t.setSelectionBackground(SELECT);
        t.setSelectionForeground(TEXT_COLOR);
        t.setDefaultRenderer(Object.class, new Cells());
        for (int i = 0; i < widths.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(px(widths[i]));
        MouseAdapter rowHover = new MouseAdapter() {
            private void update(MouseEvent e) {
                int row = e == null ? -1 : t.rowAtPoint(e.getPoint());
                int old = hoverRow(t);
                if (row != old) {
                    t.putClientProperty("winui.hoverRow", row);
                    if (old >= 0 && old < t.getRowCount()) {
                        Rectangle r = t.getCellRect(old, 0, true);
                        t.repaint(0, r.y, t.getWidth(), r.height);
                    }
                    if (row >= 0 && row < t.getRowCount()) {
                        Rectangle r = t.getCellRect(row, 0, true);
                        t.repaint(0, r.y, t.getWidth(), r.height);
                    }
                }
                t.setCursor(Cursor.getPredefinedCursor(row >= 0 && t.isEnabled()
                        ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            }
            @Override public void mouseMoved(MouseEvent e) { update(e); }
            @Override public void mouseExited(MouseEvent e) { update(null); }
        };
        t.addMouseMotionListener(rowHover);
        t.addMouseListener(rowHover);
        JTableHeader head = t.getTableHeader();
        head.setReorderingAllowed(false);
        MouseAdapter headHover = new MouseAdapter() {
            private void update(MouseEvent e) {
                int col = e == null ? -1 : head.columnAtPoint(e.getPoint());
                Object old = head.getClientProperty("winui.hoverCol");
                int oldCol = old instanceof Integer ? (Integer) old : -1;
                if (col != oldCol) {
                    head.putClientProperty("winui.hoverCol", col);
                    head.repaint();
                }
                int type = head.getCursor() == null ? Cursor.DEFAULT_CURSOR : head.getCursor().getType();
                if (type != Cursor.E_RESIZE_CURSOR && type != Cursor.W_RESIZE_CURSOR) {
                    boolean sortable = col >= 0 && t.getRowSorter() != null;
                    head.setCursor(Cursor.getPredefinedCursor(sortable ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                }
            }
            @Override public void mouseMoved(MouseEvent e) { update(e); }
            @Override public void mouseExited(MouseEvent e) { update(null); }
        };
        head.addMouseMotionListener(headHover);
        head.addMouseListener(headHover);
        head.setDefaultRenderer((table, value, selected, focus, r, c) -> {
            JLabel l = new JLabel(value.toString());
            l.setOpaque(true);
            Object hc = head.getClientProperty("winui.hoverCol");
            boolean hovered = hc instanceof Integer && (Integer) hc == c && t.getRowSorter() != null;
            l.setBackground(hovered ? HOVER : PAPER);
            l.setForeground(new Color(0x435c74));
            l.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 1, RULE), new EmptyBorder(px(5), px(10), px(5), px(4))));
            RowSorter<?> sorter = t.getRowSorter();
            if (sorter != null && !sorter.getSortKeys().isEmpty()) {
                RowSorter.SortKey key = sorter.getSortKeys().get(0);
                if (key.getColumn() == c) l.setIcon(UIManager.getIcon(key.getSortOrder() == SortOrder.ASCENDING ?
                                                        "Table.ascendingSortIcon" : "Table.descendingSortIcon"));
            }
            return l;
        });
        return t;
    }

    public static class Cells extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean selected, boolean focus, int r,
                int c) {
            super.getTableCellRendererComponent(t, v, selected, false, r, c);
            putClientProperty("html.disable", Boolean.TRUE);
            setBorder(new EmptyBorder(0, px(10), 0, px(10)));
            setIconTextGap(px(7));
            setForeground(c == 0 ? TEXT_COLOR : MUTED);
            if (!selected) {
                setBackground(r == hoverRow(t) ? HOVER : t.getBackground());
            }
            return this;
        }
    }

    public static void error(Component c, String message) {
        JOptionPane.showMessageDialog(c, message, "操作失败", JOptionPane.ERROR_MESSAGE);
    }

    public static boolean confirm(Component c, String title, String message) {
        return JOptionPane.showConfirmDialog(c, message, title, JOptionPane.OK_CANCEL_OPTION,
                                             JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION;
    }

    public static JSpinner spinner(int value, int min, int max, int step) {
        int clamped = Math.max(min, Math.min(max, value));
        JSpinner sp = new JSpinner(new SpinnerNumberModel(clamped, min, max, step));
        JSpinner.NumberEditor editor = new JSpinner.NumberEditor(sp, "#");
        sp.setEditor(editor);
        JFormattedTextField tf = editor.getTextField();
        tf.setHorizontalAlignment(SwingConstants.LEFT);
        tf.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        return sp;
    }

    public static int spinnerValue(JSpinner sp) {
        try {
            sp.commitEdit();
        } catch (java.text.ParseException ignored) {}
        return ((Number) sp.getValue()).intValue();
    }

    public static JButton dialogButton(String text, Runnable action) {
        JButton b = new JButton(text);
        handCursor(b);
        b.setPreferredSize(new Dimension(Math.max(px(86), b.getPreferredSize().width + px(8)), px(28)));
        b.addActionListener(e -> {
            ButtonModel m = b.getModel();
            m.setRollover(false);
            m.setArmed(false);
            m.setPressed(false);
            b.repaint();
            action.run();
        });
        return b;
    }

    public static java.util.List<Image> windowIcons(ShellIcon icon) {
        return Arrays.asList(
                icon.iconImage(16),
                icon.iconImage(24),
                icon.iconImage(32),
                icon.iconImage(48),
                icon.iconImage(64),
                icon.iconImage(128)
        );
    }

    public static void styleDialog(JDialog dialog, ShellIcon icon, int width, int height) {
        dialog.setUndecorated(false);
        dialog.getRootPane().setWindowDecorationStyle(JRootPane.NONE);
        dialog.setResizable(false);
        dialog.setIconImages(windowIcons(icon));
        dialog.setSize(px(width), px(height));
        dialog.setLocationRelativeTo(dialog.getOwner());
    }

    /** 创建自动定位到上次记忆目录的文件选择器。 */
    public static JFileChooser fileChooser(String memoryKey, String fallbackKey, String fallbackPath) {
        JFileChooser chooser = new JFileChooser();
        File dir = resolveRememberedDir(memoryKey, fallbackKey, fallbackPath);
        if (dir != null) {
            chooser.setCurrentDirectory(dir);
        }
        return chooser;
    }

    /** 在用户确认选择后保存所在目录，供下次打开自动定位。 */
    public static void rememberChooserDir(String memoryKey, String fallbackKey, JFileChooser chooser) {
        if (chooser == null) return;
        File selected = chooser.getSelectedFile();
        File dir = null;
        if (selected != null) {
            dir = selected.isDirectory() ? selected : selected.getParentFile();
        }
        if (dir == null || !dir.isDirectory()) {
            dir = chooser.getCurrentDirectory();
        }
        if (dir == null || !dir.isDirectory()) return;
        String abs = dir.getAbsolutePath();
        Preferences prefs = Preferences.userNodeForPackage(WinUI.class);
        if (memoryKey != null && !memoryKey.isEmpty()) {
            prefs.put("last.dir." + memoryKey, abs);
        }
        if (fallbackKey != null && !fallbackKey.isEmpty()) {
            prefs.put("last.dir." + fallbackKey, abs);
        }
        try {
            prefs.flush();
        } catch (Exception ignored) {}
    }

    private static File resolveRememberedDir(String memoryKey, String fallbackKey, String fallbackPath) {
        Preferences prefs = Preferences.userNodeForPackage(WinUI.class);
        for (String key : new String[] {memoryKey, fallbackKey}) {
            if (key == null || key.isEmpty()) continue;
            String saved = prefs.get("last.dir." + key, "").trim();
            if (!saved.isEmpty()) {
                File dir = new File(saved);
                if (dir.isDirectory()) return dir;
            }
        }
        if (fallbackPath != null && !fallbackPath.trim().isEmpty()) {
            File f = new File(fallbackPath.trim());
            if (f.isDirectory()) return f;
            File parent = f.getParentFile();
            if (parent != null && parent.isDirectory()) return parent;
        }
        return null;
    }
}
