package FTP.Util;

import javax.swing.*;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.basic.*;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;

import static FTP.Util.WinUI.*;

/** 非 Windows 平台上为所有 Swing 标准控件提供扁平的 Windows 10 外观。 */
public final class WinTheme {
    private static final Color BORDER = new Color(0xadadad);
    private static final Color BORDER_HOVER = new Color(0x7a7a7a);
    private static final Color CHECK_BORDER = new Color(0x555555);
    private static final Color BTN_BG = new Color(0xe1e1e1);
    private static final Color DISABLED_BG = new Color(0xf0f0f0);
    private static final Color DISABLED_TEXT = new Color(0x8c8c8c);
    private static final Color PRESSED_BORDER = new Color(0x005499);
    private static final Color POPUP_BORDER = new Color(0xcccccc);
    private static final Color TRACK = new Color(0xf0f0f0);
    private static final Color THUMB = new Color(0xcdcdcd);
    private static final Color THUMB_HOVER = new Color(0xa6a6a6);
    private static final Color THUMB_PRESS = new Color(0x606060);
    private static final Color PROGRESS_GREEN = new Color(0x06b025);

    private WinTheme() {}

    static void install() {
        ColorUIResource paper = new ColorUIResource(PAPER);
        ColorUIResource bar = new ColorUIResource(BAR);
        ColorUIResource text = new ColorUIResource(TEXT_COLOR);
        ColorUIResource muted = new ColorUIResource(MUTED);
        ColorUIResource select = new ColorUIResource(SELECT);
        ColorUIResource hover = new ColorUIResource(HOVER);
        ColorUIResource rule = new ColorUIResource(RULE);
        ColorUIResource disabledText = new ColorUIResource(DISABLED_TEXT);
        javax.swing.border.Border empty = new BorderUIResource.EmptyBorderUIResource(0, 0, 0, 0);

        // 按钮与切换按钮
        UIManager.put("ButtonUI", WinButtonUI.class.getName());
        UIManager.put("ToggleButtonUI", WinToggleButtonUI.class.getName());
        UIManager.put("Button.rollover", Boolean.TRUE);
        UIManager.put("Button.border", new BorderUIResource.EmptyBorderUIResource(px(4), px(14), px(4), px(14)));
        UIManager.put("ToggleButton.border", new BorderUIResource.EmptyBorderUIResource(px(4), px(12), px(4), px(12)));

        // 下拉菜单
        UIManager.put("ComboBoxUI", WinComboBoxUI.class.getName());
        UIManager.put("ComboBox.background", paper);
        UIManager.put("ComboBox.foreground", text);
        UIManager.put("ComboBox.selectionBackground", select);
        UIManager.put("ComboBox.selectionForeground", text);
        UIManager.put("ComboBox.disabledBackground", new ColorUIResource(DISABLED_BG));
        UIManager.put("ComboBox.disabledForeground", muted);
        UIManager.put("ComboBox.buttonBackground", paper);
        UIManager.put("ComboBox.border", new BorderUIResource.EmptyBorderUIResource(0, 0, 0, 0));

        // 数字微调框
        UIManager.put("SpinnerUI", WinSpinnerUI.class.getName());
        UIManager.put("Spinner.background", paper);
        UIManager.put("Spinner.foreground", text);
        UIManager.put("Spinner.border", empty);

        // 选项卡
        UIManager.put("TabbedPaneUI", WinTabbedPaneUI.class.getName());
        UIManager.put("TabbedPane.background", bar);
        UIManager.put("TabbedPane.foreground", text);
        UIManager.put("TabbedPane.selected", paper);
        UIManager.put("TabbedPane.contentAreaColor", paper);
        UIManager.put("TabbedPane.contentOpaque", Boolean.TRUE);
        UIManager.put("TabbedPane.tabsOpaque", Boolean.TRUE);
        UIManager.put("TabbedPane.tabInsets", new Insets(px(6), px(14), px(6), px(14)));
        UIManager.put("TabbedPane.selectedTabPadInsets", new Insets(0, 0, 0, 0));
        UIManager.put("TabbedPane.tabAreaInsets", new Insets(px(2), px(4), 0, px(4)));
        UIManager.put("TabbedPane.contentBorderInsets", new Insets(1, 1, 1, 1));
        UIManager.put("TabbedPane.focus", new ColorUIResource(new Color(0, 0, 0, 0)));

        // 复选框与单选按钮
        UIManager.put("CheckBoxUI", WinCheckBoxUI.class.getName());
        UIManager.put("CheckBox.icon", new CheckBoxIcon());
        UIManager.put("CheckBox.background", bar);
        UIManager.put("CheckBox.foreground", text);
        UIManager.put("CheckBox.disabledText", disabledText);
        UIManager.put("CheckBox.focus", new ColorUIResource(new Color(0, 0, 0, 0)));
        UIManager.put("RadioButtonUI", WinRadioButtonUI.class.getName());
        UIManager.put("RadioButton.icon", new RadioIcon());
        UIManager.put("RadioButton.background", bar);
        UIManager.put("RadioButton.foreground", text);
        UIManager.put("RadioButton.disabledText", disabledText);
        UIManager.put("RadioButton.focus", new ColorUIResource(new Color(0, 0, 0, 0)));

        // 文本框、密码框与多行文本
        UIManager.put("TextFieldUI", WinTextFieldUI.class.getName());
        UIManager.put("PasswordFieldUI", WinPasswordFieldUI.class.getName());
        javax.swing.border.Border fieldBorder = new BorderUIResource.CompoundBorderUIResource(
                new BorderUIResource.LineBorderUIResource(BORDER, 1),
                new BorderUIResource.EmptyBorderUIResource(textTopPad(px(3)), px(6), textBottomPad(px(3)), px(6)));
        for (String prefix : new String[] {"TextField", "PasswordField", "FormattedTextField", "TextArea", "TextPane", "EditorPane"}) {
            UIManager.put(prefix + ".background", paper);
            UIManager.put(prefix + ".foreground", text);
            UIManager.put(prefix + ".caretForeground", text);
            UIManager.put(prefix + ".selectionBackground", select);
            UIManager.put(prefix + ".selectionForeground", text);
            UIManager.put(prefix + ".inactiveBackground", new ColorUIResource(DISABLED_BG));
            UIManager.put(prefix + ".inactiveForeground", muted);
        }
        UIManager.put("TextField.border", fieldBorder);
        UIManager.put("PasswordField.border", fieldBorder);
        UIManager.put("FormattedTextField.border", fieldBorder);
        UIManager.put("TextArea.border", fieldBorder);

        // 菜单栏、菜单项与弹出菜单
        UIManager.put("MenuBarUI", WinMenuBarUI.class.getName());
        UIManager.put("MenuUI", WinMenuUI.class.getName());
        UIManager.put("MenuItemUI", WinMenuItemUI.class.getName());
        UIManager.put("CheckBoxMenuItemUI", WinCheckBoxMenuItemUI.class.getName());
        UIManager.put("RadioButtonMenuItemUI", WinRadioButtonMenuItemUI.class.getName());
        UIManager.put("PopupMenuUI", BasicPopupMenuUI.class.getName());
        UIManager.put("PopupMenuSeparatorUI", WinSeparatorUI.class.getName());
        UIManager.put("SeparatorUI", WinSeparatorUI.class.getName());
        UIManager.put("MenuBar.background", paper);
        UIManager.put("MenuBar.foreground", text);
        UIManager.put("MenuBar.border", new BorderUIResource.MatteBorderUIResource(0, 0, 1, 0, rule));
        UIManager.put("PopupMenu.background", paper);
        UIManager.put("PopupMenu.border", new BorderUIResource.CompoundBorderUIResource(
                new BorderUIResource.LineBorderUIResource(POPUP_BORDER, 1),
                new BorderUIResource.EmptyBorderUIResource(px(2), 0, px(2), 0)));
        for (String prefix : new String[] {"Menu", "MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem"}) {
            UIManager.put(prefix + ".background", paper);
            UIManager.put(prefix + ".foreground", text);
            UIManager.put(prefix + ".selectionBackground", hover);
            UIManager.put(prefix + ".selectionForeground", text);
            UIManager.put(prefix + ".disabledForeground", disabledText);
            UIManager.put(prefix + ".borderPainted", Boolean.FALSE);
            UIManager.put(prefix + ".border", new BorderUIResource.EmptyBorderUIResource(px(4), px(8), px(4), px(10)));
            UIManager.put(prefix + ".opaque", Boolean.TRUE);
        }
        UIManager.put("Menu.background", paper);
        UIManager.put("Menu.selectionBackground", select);

        // 滚动条、分隔条、进度条、工具提示
        UIManager.put("ScrollBarUI", WinScrollBarUI.class.getName());
        UIManager.put("ScrollBar.width", px(14));
        UIManager.put("ScrollBar.background", new ColorUIResource(TRACK));
        UIManager.put("ScrollPane.border", new BorderUIResource.LineBorderUIResource(rule, 1));
        UIManager.put("SplitPane.background", rule);
        UIManager.put("SplitPane.border", empty);
        UIManager.put("SplitPaneDivider.border", empty);
        UIManager.put("SplitPaneDivider.draggingColor", new ColorUIResource(BLUE));
        UIManager.put("ProgressBarUI", WinProgressBarUI.class.getName());
        UIManager.put("ProgressBar.background", new ColorUIResource(0xe6e6e6));
        UIManager.put("ProgressBar.foreground", new ColorUIResource(PROGRESS_GREEN));
        UIManager.put("ProgressBar.selectionBackground", text);
        UIManager.put("ProgressBar.selectionForeground", text);
        UIManager.put("ProgressBar.border", new BorderUIResource.LineBorderUIResource(new Color(0xbcbcbc), 1));
        UIManager.put("ToolTip.background", paper);
        UIManager.put("ToolTip.foreground", text);
        UIManager.put("ToolTip.border", new BorderUIResource.CompoundBorderUIResource(
                new BorderUIResource.LineBorderUIResource(BORDER, 1),
                new BorderUIResource.EmptyBorderUIResource(px(4), px(8), px(4), px(8))));

        // 列表、表格、树去除默认虚线焦点框
        UIManager.put("List.background", paper);
        UIManager.put("List.foreground", text);
        UIManager.put("List.selectionBackground", select);
        UIManager.put("List.selectionForeground", text);
        UIManager.put("List.focusCellHighlightBorder", empty);
        UIManager.put("Table.focusCellHighlightBorder", empty);
        UIManager.put("Table.gridColor", rule);
        UIManager.put("Tree.drawsFocusBorderAroundIcon", Boolean.FALSE);
        UIManager.put("Tree.drawDashedFocusIndicator", Boolean.FALSE);

        // 弹窗图标（Windows 10 扁平矢量风格，替代 Java Metal 原生图标）
        UIManager.put("OptionPane.errorIcon", new WinDialogIcon(WinDialogIcon.Kind.ERROR));
        UIManager.put("OptionPane.warningIcon", new WinDialogIcon(WinDialogIcon.Kind.WARNING));
        UIManager.put("OptionPane.informationIcon", new WinDialogIcon(WinDialogIcon.Kind.INFO));
        UIManager.put("OptionPane.questionIcon", new WinDialogIcon(WinDialogIcon.Kind.QUESTION));

        // 表格排序箭头与树节点默认图标
        UIManager.put("Table.ascendingSortIcon", new SortChevronIcon(SwingConstants.NORTH));
        UIManager.put("Table.descendingSortIcon", new SortChevronIcon(SwingConstants.SOUTH));
        UIManager.put("Tree.openIcon", ShellIcon.FOLDER.icon(px(16)));
        UIManager.put("Tree.closedIcon", ShellIcon.FOLDER.icon(px(16)));
        UIManager.put("Tree.leafIcon", ShellIcon.FILE.icon(px(16)));

        // 菜单箭头与勾选/单选图标
        UIManager.put("Menu.arrowIcon", new MenuArrowIcon());
        UIManager.put("CheckBoxMenuItem.checkIcon", new MenuCheckIcon(false));
        UIManager.put("RadioButtonMenuItem.checkIcon", new MenuCheckIcon(true));

        // 文件选择器图标（替代 Metal 复古像素图标）
        UIManager.put("FileChooser.upFolderIcon", ShellIcon.UP.icon(px(16)));
        UIManager.put("FileChooser.homeFolderIcon", ShellIcon.COMPUTER.icon(px(16)));
        UIManager.put("FileChooser.newFolderIcon", ShellIcon.NEW_FOLDER.icon(px(16)));
        UIManager.put("FileChooser.listViewIcon", ShellIcon.LIST.icon(px(16)));
        UIManager.put("FileChooser.detailsViewIcon", new DetailsViewIcon());
        UIManager.put("FileView.directoryIcon", ShellIcon.FOLDER.icon(px(16)));
        UIManager.put("FileView.fileIcon", ShellIcon.FILE.icon(px(16)));
        UIManager.put("FileView.computerIcon", ShellIcon.COMPUTER.icon(px(16)));
        UIManager.put("FileView.hardDriveIcon", ShellIcon.SERVER.icon(px(16)));
        UIManager.put("FileView.floppyDriveIcon", ShellIcon.FILE.icon(px(16)));
    }

    static void drawFrame(Graphics2D g, Color color, int x, int y, int w, int h) {
        g.setColor(color);
        g.fillRect(x, y, w, 1);
        g.fillRect(x, y + h - 1, w, 1);
        g.fillRect(x, y, 1, h);
        g.fillRect(x + w - 1, y, 1, h);
    }

    private static void drawChevron(Graphics2D g, int cx, int cy, int size, int direction, Color color) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(color);
        g2.setStroke(new BasicStroke(Math.max(1.2f, size * 0.16f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double hs = size * 0.45;
        double vs = size * 0.24;
        Path2D p = new Path2D.Double();
        if (direction == SwingConstants.SOUTH) {
            p.moveTo(cx - hs, cy - vs);
            p.lineTo(cx, cy + vs);
            p.lineTo(cx + hs, cy - vs);
        } else if (direction == SwingConstants.NORTH) {
            p.moveTo(cx - hs, cy + vs);
            p.lineTo(cx, cy - vs);
            p.lineTo(cx + hs, cy + vs);
        } else if (direction == SwingConstants.WEST) {
            p.moveTo(cx + vs, cy - hs);
            p.lineTo(cx - vs, cy);
            p.lineTo(cx + vs, cy + hs);
        } else {
            p.moveTo(cx - vs, cy - hs);
            p.lineTo(cx + vs, cy);
            p.lineTo(cx - vs, cy + hs);
        }
        g2.draw(p);
        g2.dispose();
    }

    /** 扁平 Windows 10 切换按钮（用于文件选择器等标准窗口）。 */
    public static class WinToggleButtonUI extends BasicToggleButtonUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinToggleButtonUI();
        }

        @Override
        protected void installDefaults(AbstractButton b) {
            super.installDefaults(b);
            LookAndFeel.installProperty(b, "opaque", Boolean.FALSE);
            b.setRolloverEnabled(true);
            b.setFocusPainted(false);
            if (b.getBorder() == null || b.getBorder() instanceof UIResource) {
                b.setBorder(new BorderUIResource.EmptyBorderUIResource(px(4), px(12), px(4), px(12)));
            }
            handCursor(b);
        }

        @Override
        public void paint(Graphics g, JComponent c) {
            AbstractButton b = (AbstractButton) c;
            if (b.isContentAreaFilled()) {
                ButtonModel m = b.getModel();
                boolean selected = m.isSelected();
                boolean hover = b.isEnabled() && m.isRollover();
                boolean pressed = b.isEnabled() && m.isArmed() && m.isPressed();
                Color bg = !b.isEnabled() ? DISABLED_BG : (pressed || selected) ? SELECT : hover ? HOVER : BTN_BG;
                Color border = !b.isEnabled() ? RULE : pressed ? PRESSED_BORDER : (selected || hover) ? BLUE : BORDER;
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(bg);
                g2.fillRect(0, 0, c.getWidth(), c.getHeight());
                drawFrame(g2, border, 0, 0, c.getWidth(), c.getHeight());
                g2.dispose();
            }
            super.paint(g, c);
        }
    }

    /** 扁平 Windows 10 下拉框。 */
    public static class WinComboBoxUI extends BasicComboBoxUI {
        private boolean hovered;
        private final MouseAdapter hoverListener = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                hovered = true;
                if (comboBox != null) comboBox.repaint();
            }
            @Override public void mouseExited(MouseEvent e) {
                if (comboBox != null) {
                    Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), comboBox);
                    if (comboBox.contains(p)) return;
                }
                hovered = false;
                if (comboBox != null) comboBox.repaint();
            }
        };

        public static ComponentUI createUI(JComponent c) {
            return new WinComboBoxUI();
        }

        @Override
        protected void installDefaults() {
            super.installDefaults();
            comboBox.setOpaque(false);
            comboBox.setBorder(new BorderUIResource.EmptyBorderUIResource(1, 1, 1, 1));
            if (!comboBox.isEditable()) {
                comboBox.setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
            }
        }

        @Override
        protected void installListeners() {
            super.installListeners();
            comboBox.addMouseListener(hoverListener);
        }

        @Override
        protected void uninstallListeners() {
            comboBox.removeMouseListener(hoverListener);
            super.uninstallListeners();
        }

        @Override
        protected ComboBoxEditor createEditor() {
            ComboBoxEditor ce = super.createEditor();
            Component comp = ce.getEditorComponent();
            if (comp instanceof JTextField) {
                JTextField tf = (JTextField) comp;
                tf.setBorder(new javax.swing.border.EmptyBorder(
                        textTopPad(px(3)), px(6), textBottomPad(px(3)), px(4)));
                tf.setOpaque(true);
            }
            return ce;
        }

        @Override
        protected JButton createArrowButton() {
            JButton btn = new JButton() {
                @Override protected void paintComponent(Graphics g) {
                    boolean enabled = comboBox != null && comboBox.isEnabled();
                    boolean open = comboBox != null && comboBox.isPopupVisible();
                    Color color = enabled ? (open || hovered || getModel().isRollover() ? BLUE : MUTED) : DISABLED_TEXT;
                    if (enabled && (getModel().isPressed() || open)) {
                        g.setColor(SELECT);
                        g.fillRect(0, 0, getWidth(), getHeight());
                    } else if (enabled && (hovered || getModel().isRollover())) {
                        g.setColor(HOVER);
                        g.fillRect(0, 0, getWidth(), getHeight());
                    }
                    drawChevron((Graphics2D) g, getWidth() / 2, getHeight() / 2, px(9), SwingConstants.SOUTH, color);
                }
            };
            btn.setBorder(BorderFactory.createEmptyBorder());
            btn.setContentAreaFilled(false);
            btn.setFocusPainted(false);
            btn.setOpaque(false);
            btn.setRolloverEnabled(true);
            btn.addMouseListener(hoverListener);
            return btn;
        }

        @Override
        protected ListCellRenderer<Object> createRenderer() {
            return new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                        boolean isSelected, boolean cellHasFocus) {
                    super.getListCellRendererComponent(list, value, index, isSelected, false);
                    boolean enabled = comboBox == null || comboBox.isEnabled();
                    setBorder(new javax.swing.border.EmptyBorder(
                            textTopPad(px(3)), index < 0 ? px(6) : px(8), textBottomPad(px(3)), px(8)));
                    if (!enabled) {
                        setBackground(DISABLED_BG);
                        setForeground(DISABLED_TEXT);
                    } else if (isSelected) {
                        setBackground(index < 0 ? PAPER : SELECT);
                        setForeground(TEXT_COLOR);
                    } else {
                        setBackground(PAPER);
                        setForeground(TEXT_COLOR);
                    }
                    return this;
                }
            };
        }

        @Override
        protected ComboPopup createPopup() {
            return new BasicComboPopup(comboBox) {
                @Override protected void configurePopup() {
                    super.configurePopup();
                    setBorder(BorderFactory.createLineBorder(BORDER, 1));
                    setBackground(PAPER);
                }
                @Override protected void configureList() {
                    super.configureList();
                    list.setBackground(PAPER);
                    list.setSelectionBackground(SELECT);
                    list.setSelectionForeground(TEXT_COLOR);
                }
            };
        }

        @Override
        public void paint(Graphics g, JComponent c) {
            Graphics2D g2 = (Graphics2D) g.create();
            boolean enabled = comboBox.isEnabled();
            boolean focused = comboBox.hasFocus() || comboBox.isPopupVisible();
            Color bg = enabled ? PAPER : DISABLED_BG;
            Color border = !enabled ? RULE : focused ? BLUE : hovered ? BLUE : BORDER;
            g2.setColor(bg);
            g2.fillRect(0, 0, c.getWidth(), c.getHeight());
            super.paint(g, c);
            drawFrame(g2, border, 0, 0, c.getWidth(), c.getHeight());
            g2.dispose();
        }

        @Override
        public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean hasFocus) {
            g.setColor(comboBox.isEnabled() ? PAPER : DISABLED_BG);
            g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
        }

        @Override
        public void paintCurrentValue(Graphics g, Rectangle bounds, boolean hasFocus) {
            super.paintCurrentValue(g, bounds, false);
        }

        @Override
        public Dimension getMinimumSize(JComponent c) {
            Dimension d = super.getMinimumSize(c);
            d.height = Math.max(d.height, px(26));
            return d;
        }
    }

    /** 扁平 Windows 10 选项卡。 */
    public static class WinTabbedPaneUI extends BasicTabbedPaneUI {
        private int hoveredTab = -1;
        private final MouseAdapter hoverListener = new MouseAdapter() {
            private void update(MouseEvent e) {
                int idx = e == null ? -1 : tabForCoordinate(tabPane, e.getX(), e.getY());
                if (idx != hoveredTab) {
                    hoveredTab = idx;
                    tabPane.repaint();
                }
                tabPane.setCursor(Cursor.getPredefinedCursor(idx >= 0 && tabPane.isEnabledAt(idx)
                        ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            }
            @Override public void mouseMoved(MouseEvent e) { update(e); }
            @Override public void mouseExited(MouseEvent e) { update(null); }
        };

        public static ComponentUI createUI(JComponent c) {
            return new WinTabbedPaneUI();
        }

        @Override
        protected void installDefaults() {
            super.installDefaults();
            tabInsets = new Insets(px(6), px(14), px(6), px(14));
            selectedTabPadInsets = new Insets(0, 0, 0, 0);
            tabAreaInsets = new Insets(px(2), px(4), 0, px(4));
            contentBorderInsets = new Insets(1, 1, 1, 1);
            highlight = RULE;
            lightHighlight = RULE;
            shadow = RULE;
            darkShadow = RULE;
        }

        @Override
        protected void installListeners() {
            super.installListeners();
            tabPane.addMouseMotionListener(hoverListener);
            tabPane.addMouseListener(hoverListener);
        }

        @Override
        protected void uninstallListeners() {
            tabPane.removeMouseMotionListener(hoverListener);
            tabPane.removeMouseListener(hoverListener);
            super.uninstallListeners();
        }

        @Override
        protected void paintTabBackground(Graphics g, int tabPlacement, int tabIndex, int x, int y, int w, int h, boolean isSelected) {
            if (isSelected) {
                g.setColor(PAPER);
                g.fillRect(x, y, w, h + 1);
                g.setColor(BLUE);
                g.fillRect(x, y, w, Math.max(2, px(2)));
            } else if (tabIndex == hoveredTab && tabPane.isEnabledAt(tabIndex)) {
                g.setColor(HOVER);
                g.fillRect(x, y + 1, w, h - 1);
            } else {
                g.setColor(BAR);
                g.fillRect(x, y + 1, w, h - 1);
            }
        }

        @Override
        protected void paintTabBorder(Graphics g, int tabPlacement, int tabIndex, int x, int y, int w, int h, boolean isSelected) {
            if (isSelected) {
                g.setColor(RULE);
                g.fillRect(x, y, 1, h);
                g.fillRect(x + w - 1, y, 1, h);
            }
        }

        @Override
        protected void paintFocusIndicator(Graphics g, int tabPlacement, Rectangle[] rects, int tabIndex,
                Rectangle iconRect, Rectangle textRect, boolean isSelected) {
            // 不绘制默认虚线焦点框。
        }

        @Override
        protected void paintContentBorder(Graphics g, int tabPlacement, int selectedIndex) {
            int w = tabPane.getWidth();
            int h = tabPane.getHeight();
            int top = calculateTabAreaHeight(tabPlacement, runCount, maxTabHeight);
            g.setColor(RULE);
            g.fillRect(0, top, w, 1);
            g.fillRect(0, h - 1, w, 1);
            g.fillRect(0, top, 1, h - top);
            g.fillRect(w - 1, top, 1, h - top);
            if (selectedIndex >= 0 && selectedIndex < rects.length) {
                Rectangle r = rects[selectedIndex];
                g.setColor(PAPER);
                g.fillRect(r.x + 1, top, Math.max(0, r.width - 2), 1);
            }
        }

        @Override
        protected int getTabLabelShiftY(int tabPlacement, int tabIndex, boolean isSelected) {
            return 0;
        }
    }

    /** 扁平 Windows 10 复选框。 */
    public static class WinCheckBoxUI extends BasicCheckBoxUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinCheckBoxUI();
        }

        @Override
        public void installDefaults(AbstractButton b) {
            super.installDefaults(b);
            LookAndFeel.installProperty(b, "opaque", Boolean.FALSE);
            b.setRolloverEnabled(true);
            b.setFocusPainted(false);
            b.setIconTextGap(px(7));
            handCursor(b);
        }

        @Override
        protected void paintFocus(Graphics g, Rectangle textRect, Dimension size) {
            // 不绘制默认虚线焦点框。
        }
    }

    private static class CheckBoxIcon implements Icon, UIResource {
        private int size() { return px(14); }
        @Override public int getIconWidth() { return size(); }
        @Override public int getIconHeight() { return size(); }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            AbstractButton b = (AbstractButton) c;
            ButtonModel m = b.getModel();
            int s = size();
            boolean checked = m.isSelected();
            boolean enabled = b.isEnabled();
            boolean hover = enabled && (m.isRollover() || m.isPressed());
            Graphics2D g2 = (Graphics2D) g.create();
            if (checked) {
                Color fill = !enabled ? new Color(0xc8c8c8) : m.isPressed() ? PRESSED_BORDER : hover ? new Color(0x1a88df) : BLUE;
                g2.setColor(fill);
                g2.fillRect(x, y, s, s);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(enabled ? PAPER : new Color(0xf5f5f5));
                g2.setStroke(new BasicStroke(Math.max(1.6f, s * 0.14f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D tick = new Path2D.Double();
                tick.moveTo(x + s * 0.22, y + s * 0.52);
                tick.lineTo(x + s * 0.42, y + s * 0.72);
                tick.lineTo(x + s * 0.78, y + s * 0.28);
                g2.draw(tick);
            } else {
                g2.setColor(!enabled ? DISABLED_BG : m.isPressed() ? SELECT : hover ? HOVER : PAPER);
                g2.fillRect(x, y, s, s);
                drawFrame(g2, !enabled ? new Color(0xbfbfbf) : hover ? BLUE : CHECK_BORDER, x, y, s, s);
            }
            g2.dispose();
        }
    }

    /** 扁平 Windows 10 单选按钮。 */
    public static class WinRadioButtonUI extends BasicRadioButtonUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinRadioButtonUI();
        }

        @Override
        public void installDefaults(AbstractButton b) {
            super.installDefaults(b);
            LookAndFeel.installProperty(b, "opaque", Boolean.FALSE);
            b.setRolloverEnabled(true);
            b.setFocusPainted(false);
            b.setIconTextGap(px(7));
            handCursor(b);
        }

        @Override
        protected void paintFocus(Graphics g, Rectangle textRect, Dimension size) {
            // 不绘制默认虚线焦点框。
        }
    }

    private static class RadioIcon implements Icon, UIResource {
        private int size() { return px(14); }
        @Override public int getIconWidth() { return size(); }
        @Override public int getIconHeight() { return size(); }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            AbstractButton b = (AbstractButton) c;
            ButtonModel m = b.getModel();
            int s = size();
            boolean checked = m.isSelected();
            boolean enabled = b.isEnabled();
            boolean hover = enabled && (m.isRollover() || m.isPressed());
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(!enabled ? DISABLED_BG : m.isPressed() ? SELECT : hover ? HOVER : PAPER);
            g2.fillOval(x, y, s - 1, s - 1);
            g2.setColor(!enabled ? new Color(0xbfbfbf) : (checked || hover) ? BLUE : CHECK_BORDER);
            g2.drawOval(x, y, s - 1, s - 1);
            if (checked) {
                int dot = Math.max(4, Math.round(s * 0.45f));
                int off = (s - 1 - dot) / 2;
                g2.setColor(!enabled ? new Color(0xa0a0a0) : BLUE);
                g2.fillOval(x + off, y + off, dot + 1, dot + 1);
            }
            g2.dispose();
        }
    }

    private static final class TextFieldBorderHandler extends MouseAdapter {
        private boolean hovered;
        private final javax.swing.text.JTextComponent comp;
        private final FocusAdapter focus = new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { comp.repaint(); }
            @Override public void focusLost(FocusEvent e) { comp.repaint(); }
        };

        private final java.beans.PropertyChangeListener enabledListener = e -> syncCursor();

        TextFieldBorderHandler(javax.swing.text.JTextComponent comp) {
            this.comp = comp;
        }

        private void syncCursor() {
            boolean en = comp.isEnabled();
            comp.setCursor(Cursor.getPredefinedCursor(en ? Cursor.TEXT_CURSOR : Cursor.DEFAULT_CURSOR));
            comp.setBackground(en ? PAPER : DISABLED_BG);
        }

        void install() {
            comp.addMouseListener(this);
            comp.addFocusListener(focus);
            comp.addPropertyChangeListener("enabled", enabledListener);
            syncCursor();
        }

        void uninstall() {
            comp.removeMouseListener(this);
            comp.removeFocusListener(focus);
            comp.removePropertyChangeListener("enabled", enabledListener);
        }

        @Override public void mouseEntered(MouseEvent e) { hovered = comp.isEnabled(); comp.repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; comp.repaint(); }

        void paintBorder(Graphics g, int w, int h) {
            if (!(comp.getBorder() instanceof UIResource)) return;
            Color color = !comp.isEnabled() ? RULE : comp.hasFocus() ? BLUE : hovered ? BORDER_HOVER : BORDER;
            Graphics2D g2 = (Graphics2D) g.create();
            drawFrame(g2, color, 0, 0, w, h);
            g2.dispose();
        }
    }

    /** 扁平 Windows 10 文本框。 */
    public static class WinTextFieldUI extends BasicTextFieldUI {
        private TextFieldBorderHandler handler;

        public static ComponentUI createUI(JComponent c) {
            return new WinTextFieldUI();
        }

        @Override
        protected void installListeners() {
            super.installListeners();
            handler = new TextFieldBorderHandler(getComponent());
            handler.install();
        }

        @Override
        protected void uninstallListeners() {
            if (handler != null) handler.uninstall();
            super.uninstallListeners();
        }

        @Override
        protected void paintSafely(Graphics g) {
            super.paintSafely(g);
            if (handler != null) handler.paintBorder(g, getComponent().getWidth(), getComponent().getHeight());
        }
    }

    /** 扁平 Windows 10 密码框。 */
    public static class WinPasswordFieldUI extends BasicPasswordFieldUI {
        private TextFieldBorderHandler handler;

        public static ComponentUI createUI(JComponent c) {
            return new WinPasswordFieldUI();
        }

        @Override
        protected void installListeners() {
            super.installListeners();
            handler = new TextFieldBorderHandler(getComponent());
            handler.install();
        }

        @Override
        protected void uninstallListeners() {
            if (handler != null) handler.uninstall();
            super.uninstallListeners();
        }

        @Override
        protected void paintSafely(Graphics g) {
            super.paintSafely(g);
            if (handler != null) handler.paintBorder(g, getComponent().getWidth(), getComponent().getHeight());
        }
    }

    /** 扁平菜单栏。 */
    public static class WinMenuBarUI extends BasicMenuBarUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinMenuBarUI();
        }
    }

    /** 扁平菜单。 */
    public static class WinMenuUI extends BasicMenuUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinMenuUI();
        }

        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionBackground = HOVER;
            selectionForeground = TEXT_COLOR;
            handCursor(menuItem);
        }
    }

    /** 扁平菜单项。 */
    public static class WinMenuItemUI extends BasicMenuItemUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinMenuItemUI();
        }

        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionBackground = HOVER;
            selectionForeground = TEXT_COLOR;
            handCursor(menuItem);
        }
    }

    /** 扁平复选菜单项。 */
    public static class WinCheckBoxMenuItemUI extends BasicCheckBoxMenuItemUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinCheckBoxMenuItemUI();
        }

        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionBackground = HOVER;
            selectionForeground = TEXT_COLOR;
            handCursor(menuItem);
        }
    }

    /** 扁平单选菜单项。 */
    public static class WinRadioButtonMenuItemUI extends BasicRadioButtonMenuItemUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinRadioButtonMenuItemUI();
        }

        @Override
        protected void installDefaults() {
            super.installDefaults();
            selectionBackground = HOVER;
            selectionForeground = TEXT_COLOR;
            handCursor(menuItem);
        }
    }

    /** 扁平菜单分隔线。 */
    public static class WinSeparatorUI extends BasicPopupMenuSeparatorUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinSeparatorUI();
        }

        @Override
        public void paint(Graphics g, JComponent c) {
            g.setColor(new Color(0xe1e1e1));
            int y = c.getHeight() / 2;
            g.fillRect(px(8), y, Math.max(0, c.getWidth() - px(16)), 1);
        }

        @Override
        public Dimension getPreferredSize(JComponent c) {
            return new Dimension(0, px(7));
        }
    }

    /** 扁平 Windows 10 滚动条。 */
    public static class WinScrollBarUI extends BasicScrollBarUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinScrollBarUI();
        }

        @Override
        protected void configureScrollBarColors() {
            trackColor = TRACK;
            thumbColor = THUMB;
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return arrowButton(orientation);
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return arrowButton(orientation);
        }

        private JButton arrowButton(int orientation) {
            JButton b = new JButton() {
                @Override protected void paintComponent(Graphics g) {
                    boolean hover = getModel().isRollover();
                    boolean pressed = getModel().isPressed();
                    g.setColor(pressed ? new Color(0x606060) : hover ? new Color(0xdadada) : TRACK);
                    g.fillRect(0, 0, getWidth(), getHeight());
                    Color arrow = pressed ? PAPER : new Color(0x606060);
                    drawChevron((Graphics2D) g, getWidth() / 2, getHeight() / 2, px(7), orientation, arrow);
                }
                @Override public Dimension getPreferredSize() {
                    int s = px(14);
                    return new Dimension(s, s);
                }
            };
            b.setBorder(BorderFactory.createEmptyBorder());
            b.setContentAreaFilled(false);
            b.setFocusPainted(false);
            b.setOpaque(false);
            b.setRolloverEnabled(true);
            return b;
        }

        @Override
        protected void paintTrack(Graphics g, JComponent c, Rectangle trackBounds) {
            g.setColor(TRACK);
            g.fillRect(trackBounds.x, trackBounds.y, trackBounds.width, trackBounds.height);
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !scrollbar.isEnabled()) return;
            Color color = isDragging ? THUMB_PRESS : isThumbRollover() ? THUMB_HOVER : THUMB;
            int pad = px(2);
            g.setColor(color);
            if (scrollbar.getOrientation() == JScrollBar.VERTICAL) {
                g.fillRect(thumbBounds.x + pad, thumbBounds.y, Math.max(2, thumbBounds.width - pad * 2), thumbBounds.height);
            } else {
                g.fillRect(thumbBounds.x, thumbBounds.y + pad, thumbBounds.width, Math.max(2, thumbBounds.height - pad * 2));
            }
        }
    }

    /** 扁平 Windows 10 进度条。 */
    public static class WinProgressBarUI extends BasicProgressBarUI {
        public static ComponentUI createUI(JComponent c) {
            return new WinProgressBarUI();
        }

        @Override
        protected void paintDeterminate(Graphics g, JComponent c) {
            Insets b = progressBar.getInsets();
            int w = progressBar.getWidth() - b.left - b.right;
            int h = progressBar.getHeight() - b.top - b.bottom;
            if (w <= 0 || h <= 0) return;
            int amount = getAmountFull(b, w, h);
            g.setColor(progressBar.getBackground());
            g.fillRect(b.left, b.top, w, h);
            if (amount > 0) {
                g.setColor(progressBar.getForeground());
                g.fillRect(b.left, b.top, amount, h);
            }
            if (progressBar.isStringPainted()) {
                paintString(g, b.left, b.top, w, h, amount, b);
            }
        }
    }

    /** 扁平 Windows 10/11 数字微调框：外框统一包裹输入框与上下实心三角按钮。 */
    public static class WinSpinnerUI extends BasicSpinnerUI {
        private boolean hovered;
        private boolean focused;

        private final MouseAdapter hoverListener = new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                hovered = true;
                if (spinner != null) spinner.repaint();
            }
            @Override public void mouseExited(MouseEvent e) {
                if (spinner != null) {
                    Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), spinner);
                    if (spinner.contains(p)) return;
                }
                hovered = false;
                if (spinner != null) spinner.repaint();
            }
        };

        private final FocusAdapter focusListener = new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) {
                focused = true;
                if (spinner != null) spinner.repaint();
            }
            @Override public void focusLost(FocusEvent e) {
                focused = false;
                if (spinner != null) spinner.repaint();
            }
        };

        public static ComponentUI createUI(JComponent c) {
            return new WinSpinnerUI();
        }

        @Override
        protected void installDefaults() {
            super.installDefaults();
            spinner.setOpaque(false);
            spinner.setBorder(new BorderUIResource.EmptyBorderUIResource(1, 1, 1, 1));
        }

        @Override
        protected void installListeners() {
            super.installListeners();
            spinner.addMouseListener(hoverListener);
        }

        @Override
        protected void uninstallListeners() {
            spinner.removeMouseListener(hoverListener);
            super.uninstallListeners();
        }

        @Override
        protected LayoutManager createLayout() {
            return new LayoutManager() {
                @Override public void addLayoutComponent(String name, Component comp) {}
                @Override public void removeLayoutComponent(Component comp) {}
                @Override public Dimension preferredLayoutSize(Container parent) {
                    Dimension ed = spinner.getEditor() != null ? spinner.getEditor().getPreferredSize() : new Dimension(px(64), px(22));
                    Insets in = parent.getInsets();
                    int bw = px(20);
                    return new Dimension(ed.width + bw + in.left + in.right, Math.max(px(28), ed.height + in.top + in.bottom));
                }
                @Override public Dimension minimumLayoutSize(Container parent) {
                    Dimension d = preferredLayoutSize(parent);
                    return new Dimension(Math.min(d.width, px(76)), Math.max(px(28), d.height));
                }
                @Override public void layoutContainer(Container parent) {
                    Insets in = parent.getInsets();
                    int w = parent.getWidth() - in.left - in.right;
                    int h = parent.getHeight() - in.top - in.bottom;
                    int bw = Math.min(px(20), Math.max(px(16), w / 3));
                    int topH = h / 2;
                    int botH = h - topH;
                    Component editor = spinner.getEditor();
                    Component next = findChild("Spinner.nextButton");
                    Component prev = findChild("Spinner.previousButton");
                    if (editor != null) editor.setBounds(in.left, in.top, Math.max(0, w - bw), h);
                    if (next != null) next.setBounds(in.left + w - bw, in.top, bw, topH);
                    if (prev != null) prev.setBounds(in.left + w - bw, in.top + topH, bw, botH);
                }
                private Component findChild(String name) {
                    for (Component c : spinner.getComponents()) {
                        if (name.equals(c.getName())) return c;
                    }
                    return null;
                }
            };
        }

        @Override
        protected JComponent createEditor() {
            JComponent editor = super.createEditor();
            prepareEditor(editor);
            return editor;
        }

        @Override
        protected void replaceEditor(JComponent oldEditor, JComponent newEditor) {
            cleanupEditor(oldEditor);
            super.replaceEditor(oldEditor, newEditor);
            prepareEditor(newEditor);
        }

        private void prepareEditor(JComponent editor) {
            if (editor == null) return;
            editor.setBorder(BorderFactory.createEmptyBorder());
            editor.setOpaque(false);
            if (editor instanceof JSpinner.DefaultEditor) {
                JFormattedTextField tf = ((JSpinner.DefaultEditor) editor).getTextField();
                tf.setBorder(new javax.swing.border.EmptyBorder(textTopPad(px(3)), px(7), textBottomPad(px(3)), px(4)));
                tf.setOpaque(true);
                tf.setBackground(spinner.isEnabled() ? PAPER : DISABLED_BG);
                tf.setForeground(spinner.isEnabled() ? TEXT_COLOR : MUTED);
                tf.setHorizontalAlignment(SwingConstants.LEFT);
                tf.removeFocusListener(focusListener);
                tf.removeMouseListener(hoverListener);
                tf.addFocusListener(focusListener);
                tf.addMouseListener(hoverListener);
            }
        }

        private void cleanupEditor(JComponent editor) {
            if (editor instanceof JSpinner.DefaultEditor) {
                JFormattedTextField tf = ((JSpinner.DefaultEditor) editor).getTextField();
                tf.removeFocusListener(focusListener);
                tf.removeMouseListener(hoverListener);
            }
        }

        @Override
        public void paint(Graphics g, JComponent c) {
            Graphics2D g2 = (Graphics2D) g.create();
            boolean enabled = spinner.isEnabled();
            if (spinner.getEditor() instanceof JSpinner.DefaultEditor) {
                JFormattedTextField tf = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
                tf.setBackground(enabled ? PAPER : DISABLED_BG);
                tf.setForeground(enabled ? TEXT_COLOR : MUTED);
            }
            g2.setColor(enabled ? PAPER : DISABLED_BG);
            g2.fillRect(0, 0, c.getWidth(), c.getHeight());
            super.paint(g, c);
            Color border = !enabled ? RULE : (focused || hovered) ? BLUE : BORDER;
            drawFrame(g2, border, 0, 0, c.getWidth(), c.getHeight());
            g2.dispose();
        }

        private JButton arrowButton(int direction) {
            JButton btn = new JButton() {
                @Override protected void paintComponent(Graphics g) {
                    boolean enabled = spinner != null && spinner.isEnabled();
                    boolean over = enabled && getModel().isRollover();
                    boolean pressed = enabled && getModel().isArmed() && getModel().isPressed();
                    int w = getWidth(), h = getHeight();
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    Color bg = !enabled ? DISABLED_BG : pressed ? SELECT : over ? HOVER : PAPER;
                    g2.setColor(bg);
                    g2.fillRect(0, 0, w, h);
                    // Windows 风格极细分隔线（仅左侧与中线）
                    g2.setColor(new Color(0xe5e7eb));
                    g2.fillRect(0, 0, 1, h);
                    if (direction == SwingConstants.NORTH) {
                        g2.fillRect(1, h - 1, w - 1, 1);
                    }
                    // Windows 实心三角箭头
                    Color fg = !enabled ? DISABLED_TEXT : (pressed || over ? BLUE : new Color(0x4b5563));
                    double cx = (w + 1) / 2.0;
                    double cy = h / 2.0 + (direction == SwingConstants.NORTH ? 0.5 : -0.5);
                    double hw = Math.max(2.8, px(3));
                    double hh = Math.max(2.2, px(2));
                    Path2D tri = new Path2D.Double();
                    if (direction == SwingConstants.NORTH) {
                        tri.moveTo(cx, cy - hh);
                        tri.lineTo(cx + hw, cy + hh);
                        tri.lineTo(cx - hw, cy + hh);
                    } else {
                        tri.moveTo(cx, cy + hh);
                        tri.lineTo(cx + hw, cy - hh);
                        tri.lineTo(cx - hw, cy - hh);
                    }
                    tri.closePath();
                    g2.setColor(fg);
                    g2.fill(tri);
                    g2.dispose();
                }
            };
            btn.setBorder(BorderFactory.createEmptyBorder());
            btn.setContentAreaFilled(false);
            btn.setFocusPainted(false);
            btn.setOpaque(false);
            btn.setRolloverEnabled(true);
            btn.setFocusable(false);
            btn.setInheritsPopupMenu(true);
            btn.addMouseListener(hoverListener);
            return btn;
        }

        @Override
        protected Component createNextButton() {
            JButton b = arrowButton(SwingConstants.NORTH);
            b.setName("Spinner.nextButton");
            installNextButtonListeners(b);
            return b;
        }

        @Override
        protected Component createPreviousButton() {
            JButton b = arrowButton(SwingConstants.SOUTH);
            b.setName("Spinner.previousButton");
            installPreviousButtonListeners(b);
            return b;
        }
    }

    /** Windows 10 扁平矢量弹窗图标（错误 / 警告 / 信息 / 询问）。 */
    static final class WinDialogIcon implements Icon, UIResource {
        enum Kind { ERROR, WARNING, INFO, QUESTION }

        private final Kind kind;

        WinDialogIcon(Kind kind) {
            this.kind = kind;
        }

        private int size() { return px(32); }
        @Override public int getIconWidth() { return size(); }
        @Override public int getIconHeight() { return size(); }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            int s = size();
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(x, y);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.scale(s / 32.0, s / 32.0);
            switch (kind) {
                case ERROR: {
                    g2.setColor(new Color(0xe81123));
                    g2.fillOval(1, 1, 30, 30);
                    g2.setColor(Color.WHITE);
                    g2.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.drawLine(11, 11, 21, 21);
                    g2.drawLine(21, 11, 11, 21);
                    break;
                }
                case WARNING: {
                    Path2D tri = new Path2D.Double();
                    tri.moveTo(16.0, 2.5);
                    tri.lineTo(30.2, 28.0);
                    tri.lineTo(1.8, 28.0);
                    tri.closePath();
                    g2.setColor(new Color(0xffb900));
                    g2.fill(tri);
                    g2.setColor(new Color(0xd89b00));
                    g2.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.draw(tri);
                    g2.setColor(new Color(0x202020));
                    g2.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.drawLine(16, 11, 16, 19);
                    g2.fillOval(14, 22, 4, 4);
                    break;
                }
                case INFO: {
                    g2.setColor(new Color(0x0078d7));
                    g2.fillOval(1, 1, 30, 30);
                    g2.setColor(Color.WHITE);
                    g2.fillOval(14, 7, 4, 4);
                    g2.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.drawLine(16, 14, 16, 23);
                    break;
                }
                case QUESTION: {
                    g2.setColor(new Color(0x0078d7));
                    g2.fillOval(1, 1, 30, 30);
                    g2.setColor(Color.WHITE);
                    g2.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    Path2D q = new Path2D.Double();
                    q.moveTo(11.6, 11.4);
                    q.curveTo(11.6, 8.2, 13.7, 6.8, 16.2, 6.8);
                    q.curveTo(18.9, 6.8, 20.8, 8.4, 20.8, 10.9);
                    q.curveTo(20.8, 13.1, 19.3, 14.3, 17.6, 15.2);
                    q.curveTo(16.3, 15.9, 16.0, 16.8, 16.0, 18.2);
                    g2.draw(q);
                    g2.fillOval(14, 21, 4, 4);
                    break;
                }
            }
            g2.dispose();
        }
    }

    private static final class SortChevronIcon implements Icon, UIResource {
        private final int direction;
        SortChevronIcon(int direction) { this.direction = direction; }
        @Override public int getIconWidth() { return px(10); }
        @Override public int getIconHeight() { return px(10); }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            drawChevron((Graphics2D) g, x + getIconWidth() / 2, y + getIconHeight() / 2, px(7), direction, MUTED);
        }
    }

    private static final class MenuArrowIcon implements Icon, UIResource {
        @Override public int getIconWidth() { return px(8); }
        @Override public int getIconHeight() { return px(10); }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            boolean en = c == null || c.isEnabled();
            drawChevron((Graphics2D) g, x + getIconWidth() / 2, y + getIconHeight() / 2, px(7), SwingConstants.EAST,
                    en ? TEXT_COLOR : DISABLED_TEXT);
        }
    }

    private static final class MenuCheckIcon implements Icon, UIResource {
        private final boolean radio;
        MenuCheckIcon(boolean radio) { this.radio = radio; }
        private int size() { return px(12); }
        @Override public int getIconWidth() { return size(); }
        @Override public int getIconHeight() { return size(); }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            if (!(c instanceof AbstractButton)) return;
            AbstractButton b = (AbstractButton) c;
            if (!b.isSelected()) return;
            int s = size();
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(b.isEnabled() ? BLUE : DISABLED_TEXT);
            if (radio) {
                int dot = Math.max(4, Math.round(s * 0.48f));
                int off = (s - dot) / 2;
                g2.fillOval(x + off, y + off, dot, dot);
            } else {
                g2.setStroke(new BasicStroke(Math.max(1.6f, s * 0.16f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D tick = new Path2D.Double();
                tick.moveTo(x + s * 0.16, y + s * 0.52);
                tick.lineTo(x + s * 0.40, y + s * 0.76);
                tick.lineTo(x + s * 0.84, y + s * 0.26);
                g2.draw(tick);
            }
            g2.dispose();
        }
    }

    private static final class DetailsViewIcon implements Icon, UIResource {
        private int size() { return px(16); }
        @Override public int getIconWidth() { return size(); }
        @Override public int getIconHeight() { return size(); }
        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            int s = size();
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(x, y);
            g2.scale(s / 16.0, s / 16.0);
            g2.setColor(MUTED);
            for (int ry : new int[] {3, 7, 11}) {
                g2.fillRect(1, ry, 2, 2);
                g2.fillRect(4, ry, 6, 2);
                g2.fillRect(12, ry, 3, 2);
            }
            g2.dispose();
        }
    }
}
