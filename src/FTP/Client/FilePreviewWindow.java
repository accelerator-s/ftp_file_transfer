package FTP.Client;

import FTP.Util.ShellIcon;
import FTP.Util.Util;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import javax.swing.event.CaretListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

import static FTP.Util.ShellIcon.*;
import static FTP.Util.WinUI.*;

/** Windows 10 风格文件预览窗口。 */
final class FilePreviewWindow extends JFrame {
    private static final Set<String> TEXT_EXTS = new HashSet<>(Arrays.asList(
            "txt", "log", "json", "xml", "yaml", "yml", "ini", "properties", "conf", "cfg", "toml",
            "java", "py", "js", "ts", "jsx", "tsx", "c", "h", "cpp", "hpp", "cs", "go", "rs", "rb", "php",
            "html", "htm", "css", "scss", "sql", "sh", "bat", "ps1", "gradle", "kt", "swift", "r", "vue",
            "gitignore", "env", "readme", "license"
    ));
    private static final Set<String> MD_EXTS = new HashSet<>(Arrays.asList("md", "markdown", "mdown"));
    private static final Set<String> DELIM_EXTS = new HashSet<>(Arrays.asList("csv", "tsv"));
    private static final Set<String> IMAGE_EXTS = new HashSet<>(Arrays.asList("png", "jpg", "jpeg", "gif", "bmp"));
    private static final Set<String> OOXML_EXTS = new HashSet<>(Arrays.asList("docx", "xlsx", "pptx"));
    private static final Set<String> LEGACY_DOC_EXTS = new HashSet<>(Arrays.asList("doc", "xls", "ppt", "pdf", "rtf", "odt", "ods", "odp"));
    // 严格白名单：禁止自动使用系统程序打开可执行文件、脚本或安装包
    private static final Set<String> EXTERNAL_ALLOWLIST = new HashSet<>(Arrays.asList(
            "doc", "docx", "xls", "xlsx", "ppt", "pptx", "pdf", "rtf", "odt", "ods", "odp",
            "txt", "md", "markdown", "csv", "tsv", "log", "json", "xml", "yaml", "yml",
            "png", "jpg", "jpeg", "gif", "bmp", "webp", "svg", "mp3", "wav", "mp4", "webm"
    ));

    interface SaveCallback {
        void save(byte[] data, Runnable onSuccess, Consumer<String> onError);
    }

    private static final Color BADGE_FG = new Color(0x163758);

    private final String fileName;
    private final long fileSize;
    private final String ext;
    private final Path tempFile;
    private final Consumer<File> saveAsAction;
    private final Runnable externalOpenAction;
    private final JLabel statusLeft = new JLabel();
    private final JLabel statusRight = new JLabel();
    private final JPanel body = panel(new BorderLayout(), PAPER);
    private final JPanel top = panel(new BorderLayout(), BAR);
    private final JPanel subBar = panel(new BorderLayout(px(8), 0), PAPER);
    private final JPanel foot = panel(new BorderLayout(), BAR);

    private String baseTitle;
    private boolean dirty;
    private boolean saving;
    private Runnable triggerSave;
    private final List<Consumer<Boolean>> dirtyListeners = new ArrayList<>();

    private FilePreviewWindow(String fileName, long fileSize, ShellIcon icon,
                              Path tempFile, Consumer<File> saveAsAction, Runnable externalOpenAction,
                              boolean showHeader) {
        super(fileName);
        this.fileName = fileName;
        this.baseTitle = fileName;
        this.fileSize = fileSize;
        this.ext = extensionOf(fileName);
        this.tempFile = tempFile;
        this.saveAsAction = saveAsAction;
        this.externalOpenAction = externalOpenAction;

        setUndecorated(false);
        getRootPane().setWindowDecorationStyle(JRootPane.NONE);
        setResizable(true);
        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        setIconImages(windowIcons(icon));
        bindWindowMemory(this, "FTP.Client.FilePreviewWindow", px(960), px(680), px(560), px(400));

        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                requestClose();
            }
        });

        JPanel root = panel(new BorderLayout(), PAPER);
        setContentPane(root);

        if (showHeader) {
            JPanel header = panel(new BorderLayout(px(10), 0), BAR);
            header.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(0, 0, 1, 0, RULE),
                    new EmptyBorder(px(7), px(14), px(7), px(12))));
            JPanel leftTitle = panel(new FlowLayout(FlowLayout.LEFT, px(8), 0), null);
            JLabel nameLabel = label(fileName, icon, 20);
            nameLabel.setFont(FONT.deriveFont(Font.BOLD, fontSize(13.5f)));
            nameLabel.setForeground(TEXT_COLOR);
            JLabel headerDot = new JLabel(dotIcon(px(7), new Color(0x0078d7)));
            headerDot.setVisible(false);
            dirtyListeners.add(headerDot::setVisible);
            leftTitle.add(nameLabel);
            leftTitle.add(headerDot);
            header.add(leftTitle, BorderLayout.CENTER);

            JPanel rightActions = panel(new FlowLayout(FlowLayout.RIGHT, px(6), 0), null);
            if (externalOpenAction != null && isExternalAllowed(ext)) {
                rightActions.add(winBtn("用系统程序打开", externalOpenAction));
            }
            if (saveAsAction != null) {
                rightActions.add(winBtn("另存为…", this::saveAs));
            }
            header.add(rightActions, BorderLayout.EAST);
            top.add(header, BorderLayout.NORTH);
        }

        subBar.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(0, 0, 1, 0, RULE),
                new EmptyBorder(px(5), px(12), px(5), px(12))));
        subBar.setVisible(false);
        top.add(subBar, BorderLayout.CENTER);
        root.add(top, BorderLayout.NORTH);
        root.add(body, BorderLayout.CENTER);

        foot.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(1, 0, 0, 0, RULE),
                new EmptyBorder(px(4), px(12), px(4), px(12))));
        statusLeft.setForeground(MUTED);
        statusLeft.setFont(FONT.deriveFont(fontSize(12f)));
        statusRight.setText(formatFileSize(fileSize) + "    " + (ext.isEmpty() ? "文件" : ext.toUpperCase(Locale.ROOT)));
        statusRight.setForeground(MUTED);
        statusRight.setFont(FONT.deriveFont(fontSize(12f)));
        foot.add(statusLeft, BorderLayout.WEST);
        foot.add(statusRight, BorderLayout.EAST);
        root.add(foot, BorderLayout.SOUTH);

        shortcut(root, "ESCAPE", this::requestClose);
        shortcut(root, "control W", this::requestClose);
    }

    private static Icon dotIcon(int size, Color color) {
        int s = Math.max(4, size);
        return new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.fillOval(x, y, s, s);
                g2.dispose();
            }
            @Override public int getIconWidth() { return s; }
            @Override public int getIconHeight() { return s; }
        };
    }

    private void setBaseTitle(String title) {
        this.baseTitle = title;
        updateTitle();
    }

    private void updateTitle() {
        setTitle(dirty ? "• " + baseTitle : baseTitle);
    }

    private void setDirty(boolean value) {
        if (this.dirty == value) return;
        this.dirty = value;
        updateTitle();
        for (Consumer<Boolean> l : dirtyListeners) l.accept(value);
    }

    private void requestClose() {
        if (saving) return;
        if (!dirty || triggerSave == null) {
            dispose();
            return;
        }
        Object[] options = {"保存", "不保存", "取消"};
        int choice = JOptionPane.showOptionDialog(
                this,
                "是否将更改保存到“" + fileName + "”？",
                "未保存的更改",
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[0]
        );
        if (choice == JOptionPane.YES_OPTION) {
            runSave(this::dispose);
        } else if (choice == JOptionPane.NO_OPTION) {
            dispose();
        }
    }

    private Runnable afterSaveCallback;

    private void runSave(Runnable afterSave) {
        if (triggerSave == null || saving) return;
        afterSaveCallback = afterSave;
        triggerSave.run();
    }

    private void performRemoteSave(SaveCallback remoteSave, byte[] data, Runnable localSuccess) {
        if (remoteSave == null || saving) return;
        saving = true;
        statusLeft.setText("正在保存…");
        remoteSave.save(data, () -> {
            saving = false;
            setDirty(false);
            if (localSuccess != null) localSuccess.run();
            Runnable cb = afterSaveCallback;
            afterSaveCallback = null;
            if (cb != null) cb.run();
        }, err -> {
            saving = false;
            afterSaveCallback = null;
            error(this, "保存失败，" + err);
        });
    }

    static String extensionOf(String name) {
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean isTextExt(String ext) { return TEXT_EXTS.contains(ext); }
    static boolean isMarkdownExt(String ext) { return MD_EXTS.contains(ext); }
    static boolean isDelimitedExt(String ext) { return DELIM_EXTS.contains(ext); }
    static boolean isImageExt(String ext) { return IMAGE_EXTS.contains(ext); }
    static boolean isOoxmlExt(String ext) { return OOXML_EXTS.contains(ext); }
    static boolean isLegacyOfficeOrPdf(String ext) { return LEGACY_DOC_EXTS.contains(ext); }
    static boolean isExternalAllowed(String ext) { return EXTERNAL_ALLOWLIST.contains(ext); }

    static boolean canBuiltinPreview(String fileName) {
        String ext = extensionOf(fileName);
        if (ext.isEmpty()) {
            return TEXT_EXTS.contains(fileName.toLowerCase(Locale.ROOT));
        }
        return isTextExt(ext) || isMarkdownExt(ext) || isDelimitedExt(ext) || isImageExt(ext) || isOoxmlExt(ext);
    }

    static boolean canPreview(String fileName) {
        return canBuiltinPreview(fileName) || isLegacyOfficeOrPdf(extensionOf(fileName));
    }

    /** 安全打开本地缓存文件（仅限白名单扩展名）。 */
    static void openWithSystem(Path file, Component parent) throws IOException {
        String ext = extensionOf(file.getFileName().toString());
        if (!isExternalAllowed(ext)) {
            throw new IOException("不支持直接打开此类文件，请使用“下载”保存到本地。");
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file.toFile());
                return;
            }
        } catch (IOException | UnsupportedOperationException ignored) {
            // Linux 等桌面环境回退 xdg-open
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("linux")) {
            new ProcessBuilder("xdg-open", file.toAbsolutePath().toString()).start();
            return;
        }
        if (os.contains("mac")) {
            new ProcessBuilder("open", file.toAbsolutePath().toString()).start();
            return;
        }
        throw new IOException("当前系统不支持自动调用默认程序，请使用“另存为…”保存到本地打开。");
    }

    static void showTextOrMarkdown(String fileName, long fileSize, ShellIcon icon, byte[] bytes,
                                   boolean markdown, boolean canWrite, SaveCallback remoteSave,
                                   Path tempFile, Consumer<File> saveAs, Runnable extOpen) {
        if (markdown) {
            FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, false);
            w.loadMarkdownView(bytes, canWrite, remoteSave);
            w.setVisible(true);
        } else {
            FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, false);
            w.loadNotepadView(bytes, canWrite, remoteSave);
            w.setVisible(true);
        }
    }

    static void showDelimited(String fileName, long fileSize, ShellIcon icon, byte[] bytes,
                              char delimiter, boolean canWrite, SaveCallback remoteSave,
                              Path tempFile, Consumer<File> saveAs, Runnable extOpen) {
        FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, true);
        w.loadDelimitedView(bytes, delimiter, canWrite, remoteSave);
        w.setVisible(true);
    }

    static void showDocx(String fileName, long fileSize, ShellIcon icon, String html, String editableText,
                         boolean canWrite, SaveCallback remoteSave,
                         Path tempFile, Consumer<File> saveAs, Runnable extOpen) {
        FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, true);
        w.loadDocxView(html, editableText, canWrite, remoteSave);
        w.setVisible(true);
    }

    static void showImage(String fileName, long fileSize, ShellIcon icon, byte[] bytes,
                          Path tempFile, Consumer<File> saveAs, Runnable extOpen) throws IOException {
        String ext = extensionOf(fileName);
        Image img;
        int iw, ih;
        if ("gif".equals(ext)) {
            ImageIcon gif = new ImageIcon(bytes);
            if (gif.getIconWidth() <= 0 || gif.getIconHeight() <= 0) throw new IOException("无法解码图片内容。");
            img = gif.getImage();
            iw = gif.getIconWidth();
            ih = gif.getIconHeight();
        } else {
            BufferedImage bi = ImageIO.read(new ByteArrayInputStream(bytes));
            if (bi == null) throw new IOException("无法解码图片内容。");
            img = bi;
            iw = bi.getWidth();
            ih = bi.getHeight();
        }
        FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, true);
        w.loadImageView(img, iw, ih);
        w.setVisible(true);
    }

    static void showHtmlDoc(String fileName, long fileSize, ShellIcon icon, String html, String statusText,
                            Path tempFile, Consumer<File> saveAs, Runnable extOpen) {
        FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, true);
        JEditorPane pane = createHtmlPane(html);
        JScrollPane sp = scroll(pane);
        sp.getViewport().setBackground(PAPER);
        w.body.add(sp, BorderLayout.CENTER);
        w.statusLeft.setText(statusText == null ? "" : statusText);
        w.setVisible(true);
    }

    static void showWorkbook(String fileName, long fileSize, ShellIcon icon,
                             List<PreviewParsers.SheetData> sheets,
                             Path tempFile, Consumer<File> saveAs, Runnable extOpen) {
        FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, true);
        JTabbedPane tabs = new JTabbedPane(JTabbedPane.BOTTOM);
        tabs.setBackground(BAR);
        for (PreviewParsers.SheetData sheet : sheets) {
            tabs.addTab(sheet.name, buildSheetPanel(sheet));
        }
        Runnable updateStatus = () -> {
            int idx = tabs.getSelectedIndex();
            if (idx >= 0 && idx < sheets.size()) {
                PreviewParsers.SheetData s = sheets.get(idx);
                w.statusLeft.setText("工作表 " + (idx + 1) + "/" + sheets.size() + "    "
                        + s.rows.size() + " 行 × " + s.headers.length + " 列"
                        + (s.truncated ? "（已截断）" : ""));
            }
        };
        tabs.addChangeListener(e -> updateStatus.run());
        updateStatus.run();
        w.body.add(tabs, BorderLayout.CENTER);
        w.setVisible(true);
    }

    static void showSlides(String fileName, long fileSize, ShellIcon icon,
                           List<PreviewParsers.SlideData> slides,
                           Path tempFile, Consumer<File> saveAs, Runnable extOpen) {
        FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, true);
        w.loadSlidesView(slides);
        w.setVisible(true);
    }

    static void showExternalCard(String fileName, long fileSize, ShellIcon icon, String reason,
                                 Path tempFile, Consumer<File> saveAs, Runnable extOpen) {
        FilePreviewWindow w = new FilePreviewWindow(fileName, fileSize, icon, tempFile, saveAs, extOpen, true);
        JPanel card = panel(new GridBagLayout(), PAPER);
        JPanel inner = panel(new BorderLayout(0, px(14)), PAPER);
        inner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(RULE),
                new EmptyBorder(px(28), px(38), px(28), px(38))));
        JLabel titleLbl = label(fileName, icon, 36);
        titleLbl.setFont(FONT.deriveFont(Font.BOLD, fontSize(15f)));
        titleLbl.setHorizontalAlignment(SwingConstants.CENTER);
        inner.add(titleLbl, BorderLayout.NORTH);

        if (reason != null && !reason.trim().isEmpty()) {
            JLabel desc = new JLabel("<html><div style='text-align:center;color:#556675;width:340px;'>"
                    + PreviewParsers.escapeHtml(reason) + "</div></html>", SwingConstants.CENTER);
            inner.add(desc, BorderLayout.CENTER);
        }

        JPanel btns = panel(new FlowLayout(FlowLayout.CENTER, px(10), 0), PAPER);
        if (extOpen != null && isExternalAllowed(extensionOf(fileName))) {
            btns.add(dialogButton("用系统程序打开", extOpen));
        }
        if (saveAs != null) {
            btns.add(dialogButton("另存为…", w::saveAs));
        }
        inner.add(btns, BorderLayout.SOUTH);
        card.add(inner);
        w.body.add(card, BorderLayout.CENTER);
        w.setVisible(true);
    }

    /** 模仿 Windows 10 记事本：菜单栏 + 满幅白色文本区 + 右下角状态栏（行/列、缩放、换行符、编码）。 */
    private void loadNotepadView(byte[] bytes, boolean canWrite, SaveCallback remoteSave) {
        boolean editable = canWrite && remoteSave != null;
        setBaseTitle(fileName + " - 记事本" + (editable ? "" : "（只读）"));
        Charset[] currentCs = {PreviewParsers.detectCharset(bytes)};
        int[] zoomPct = {100};
        String[] eolLabel = {detectEol(bytes)};
        int baseFontPx = px(14);
        String[] lastQuery = {""};
        boolean[] lastMatchCase = {false};
        boolean[] lastDown = {true};
        boolean[] suppressing = {false};
        byte[][] savedBytes = {bytes};

        JTextArea textArea = new JTextArea();
        textArea.setEditable(editable);
        textArea.setBackground(PAPER);
        textArea.setForeground(TEXT_COLOR);
        textArea.setCaretColor(TEXT_COLOR);
        textArea.setFont(monoFont(baseFontPx));
        textArea.setBorder(new EmptyBorder(px(4), px(6), px(4), px(6)));
        textArea.setLineWrap(true);
        textArea.setWrapStyleWord(true);
        javax.swing.undo.UndoManager undo = new javax.swing.undo.UndoManager();
        textArea.getDocument().addUndoableEditListener(e -> {
            if (!suppressing[0]) undo.addEdit(e.getEdit());
        });
        JScrollPane textScroll = scroll(textArea);
        textScroll.setBorder(BorderFactory.createEmptyBorder());
        textScroll.getViewport().setBackground(PAPER);
        body.add(textScroll, BorderLayout.CENTER);

        // Windows 10 记事本风格状态栏（右侧分格：行/列 | 缩放 | CRLF/LF | 编码）
        statusLeft.setText("");
        JLabel posLbl = notepadCell("", 120);
        JLabel zoomLbl = notepadCell("100%", 56);
        JLabel eolLbl = notepadCell(eolLabel[0], 56);
        JLabel encLbl = notepadCell(currentCs[0].name(), 82);
        JPanel rightCells = panel(new FlowLayout(FlowLayout.RIGHT, 0, 0), BAR);
        rightCells.add(posLbl);
        rightCells.add(zoomLbl);
        rightCells.add(eolLbl);
        rightCells.add(encLbl);
        foot.removeAll();
        foot.setBorder(new MatteBorder(1, 0, 0, 0, RULE));
        foot.add(statusLeft, BorderLayout.WEST);
        foot.add(rightCells, BorderLayout.EAST);

        Runnable updateCaret = () -> {
            try {
                int caret = textArea.getCaretPosition();
                int line = textArea.getLineOfOffset(caret);
                int col = caret - textArea.getLineStartOffset(line);
                posLbl.setText("第 " + (line + 1) + " 行，第 " + (col + 1) + " 列");
            } catch (Exception ignored) {
                posLbl.setText("第 1 行，第 1 列");
            }
        };
        CaretListener cl = e -> updateCaret.run();
        textArea.addCaretListener(cl);

        Runnable reload = () -> {
            suppressing[0] = true;
            textArea.setText(PreviewParsers.decodeText(savedBytes[0], currentCs[0]));
            textArea.setCaretPosition(0);
            suppressing[0] = false;
            undo.discardAllEdits();
            setDirty(false);
            encLbl.setText(currentCs[0].name());
            eolLbl.setText(eolLabel[0]);
            statusLeft.setText("");
            updateCaret.run();
        };

        textArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void changed() { if (!suppressing[0] && editable) setDirty(true); }
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { changed(); }
        });

        Runnable applyZoom = () -> {
            int sz = Math.max(8, Math.round(baseFontPx * zoomPct[0] / 100f));
            textArea.setFont(monoFont(sz));
            zoomLbl.setText(zoomPct[0] + "%");
        };

        Runnable doFindNext = () -> {
            if (lastQuery[0].isEmpty()) return;
            findInNotepad(textArea, lastQuery[0], lastMatchCase[0], lastDown[0], this);
        };

        Runnable openFind = () -> showNotepadFindDialog(textArea, lastQuery, lastMatchCase, lastDown);

        // 菜单栏
        JMenuBar menuBar = new JMenuBar();
        menuBar.setBackground(PAPER);
        menuBar.setBorder(new MatteBorder(0, 0, 1, 0, RULE));

        JMenu fileMenu = new JMenu("文件(F)");
        fileMenu.setMnemonic('F');
        if (editable) {
            JMenuItem saveItem = new JMenuItem("保存(S)");
            saveItem.setAccelerator(KeyStroke.getKeyStroke("control S"));
            saveItem.setEnabled(false);
            dirtyListeners.add(saveItem::setEnabled);
            this.triggerSave = () -> {
                String content = textArea.getText();
                if ("CRLF".equals(eolLabel[0])) content = content.replace("\r\n", "\n").replace("\n", "\r\n");
                byte[] out = content.getBytes(currentCs[0]);
                performRemoteSave(remoteSave, out, () -> {
                    savedBytes[0] = out;
                    statusLeft.setText("");
                });
            };
            saveItem.addActionListener(e -> runSave(null));
            fileMenu.add(saveItem);
        }
        if (saveAsAction != null) {
            JMenuItem saveAsItem = new JMenuItem("另存为(A)…");
            saveAsItem.addActionListener(e -> saveAs());
            fileMenu.add(saveAsItem);
        }
        if (externalOpenAction != null && isExternalAllowed(ext)) {
            JMenuItem openExtItem = new JMenuItem("用系统程序打开");
            openExtItem.addActionListener(e -> externalOpenAction.run());
            fileMenu.add(openExtItem);
        }
        if (fileMenu.getItemCount() > 0) fileMenu.addSeparator();
        JMenuItem exitItem = new JMenuItem("退出(X)");
        exitItem.setAccelerator(KeyStroke.getKeyStroke("control W"));
        exitItem.addActionListener(e -> requestClose());
        fileMenu.add(exitItem);

        JMenu editMenu = new JMenu("编辑(E)");
        editMenu.setMnemonic('E');
        if (editable) {
            JMenuItem undoItem = new JMenuItem("撤销(U)");
            undoItem.setAccelerator(KeyStroke.getKeyStroke("control Z"));
            undoItem.addActionListener(e -> { if (undo.canUndo()) undo.undo(); });
            JMenuItem redoItem = new JMenuItem("重做(Y)");
            redoItem.setAccelerator(KeyStroke.getKeyStroke("control Y"));
            redoItem.addActionListener(e -> { if (undo.canRedo()) undo.redo(); });
            JMenuItem cutItem = new JMenuItem("剪切(T)");
            cutItem.setAccelerator(KeyStroke.getKeyStroke("control X"));
            cutItem.addActionListener(e -> textArea.cut());
            editMenu.add(undoItem);
            editMenu.add(redoItem);
            editMenu.addSeparator();
            editMenu.add(cutItem);
        }
        JMenuItem copyItem = new JMenuItem("复制(C)");
        copyItem.setAccelerator(KeyStroke.getKeyStroke("control C"));
        copyItem.addActionListener(e -> textArea.copy());
        editMenu.add(copyItem);
        if (editable) {
            JMenuItem pasteItem = new JMenuItem("粘贴(P)");
            pasteItem.setAccelerator(KeyStroke.getKeyStroke("control V"));
            pasteItem.addActionListener(e -> textArea.paste());
            editMenu.add(pasteItem);
        }
        JMenuItem findItem = new JMenuItem("查找(F)…");
        findItem.setAccelerator(KeyStroke.getKeyStroke("control F"));
        findItem.addActionListener(e -> openFind.run());
        JMenuItem findNextItem = new JMenuItem("查找下一个(N)");
        findNextItem.setAccelerator(KeyStroke.getKeyStroke("F3"));
        findNextItem.addActionListener(e -> {
            if (lastQuery[0].isEmpty()) openFind.run();
            else doFindNext.run();
        });
        JMenuItem selectAllItem = new JMenuItem("全选(A)");
        selectAllItem.setAccelerator(KeyStroke.getKeyStroke("control A"));
        selectAllItem.addActionListener(e -> textArea.selectAll());
        editMenu.addSeparator();
        editMenu.add(findItem);
        editMenu.add(findNextItem);
        editMenu.addSeparator();
        editMenu.add(selectAllItem);

        JMenu formatMenu = new JMenu("格式(O)");
        formatMenu.setMnemonic('O');
        JCheckBoxMenuItem wrapItem = new JCheckBoxMenuItem("自动换行(W)", true);
        wrapItem.setMnemonic('W');
        wrapItem.addActionListener(e -> textArea.setLineWrap(wrapItem.isSelected()));
        formatMenu.add(wrapItem);

        JMenu viewMenu = new JMenu("查看(V)");
        viewMenu.setMnemonic('V');
        JMenu zoomMenu = new JMenu("缩放(Z)");
        JMenuItem zoomIn = new JMenuItem("放大(I)");
        zoomIn.setAccelerator(KeyStroke.getKeyStroke("control EQUALS"));
        zoomIn.addActionListener(e -> { zoomPct[0] = Math.min(500, zoomPct[0] + 10); applyZoom.run(); });
        JMenuItem zoomOut = new JMenuItem("缩小(O)");
        zoomOut.setAccelerator(KeyStroke.getKeyStroke("control MINUS"));
        zoomOut.addActionListener(e -> { zoomPct[0] = Math.max(50, zoomPct[0] - 10); applyZoom.run(); });
        JMenuItem zoomReset = new JMenuItem("恢复默认缩放");
        zoomReset.setAccelerator(KeyStroke.getKeyStroke("control 0"));
        zoomReset.addActionListener(e -> { zoomPct[0] = 100; applyZoom.run(); });
        zoomMenu.add(zoomIn);
        zoomMenu.add(zoomOut);
        zoomMenu.add(zoomReset);

        JMenu encMenu = new JMenu("编码");
        ButtonGroup encGroup = new ButtonGroup();
        for (String csName : new String[]{"UTF-8", "GBK", "ISO-8859-1"}) {
            JRadioButtonMenuItem mi = new JRadioButtonMenuItem(csName, currentCs[0].name().equalsIgnoreCase(csName));
            mi.addActionListener(e -> {
                currentCs[0] = Charset.forName(csName);
                encLbl.setText(csName);
                if (!dirty) reload.run();
            });
            encGroup.add(mi);
            encMenu.add(mi);
        }

        JCheckBoxMenuItem statusToggle = new JCheckBoxMenuItem("状态栏(S)", true);
        statusToggle.addActionListener(e -> foot.setVisible(statusToggle.isSelected()));

        viewMenu.add(zoomMenu);
        viewMenu.add(encMenu);
        viewMenu.addSeparator();
        viewMenu.add(statusToggle);

        menuBar.add(fileMenu);
        menuBar.add(editMenu);
        menuBar.add(formatMenu);
        menuBar.add(viewMenu);
        setJMenuBar(menuBar);

        if (editable) shortcut(getRootPane(), "control S", () -> runSave(null));
        textArea.addMouseWheelListener(e -> {
            if (e.isControlDown()) {
                zoomPct[0] = Math.max(50, Math.min(500, zoomPct[0] + (e.getWheelRotation() < 0 ? 10 : -10)));
                applyZoom.run();
                e.consume();
            } else {
                Container parent = textScroll.getParent();
                if (parent != null) textScroll.dispatchEvent(SwingUtilities.convertMouseEvent(textArea, e, textScroll));
            }
        });
        shortcut(getRootPane(), "control ADD", () -> { zoomPct[0] = Math.min(500, zoomPct[0] + 10); applyZoom.run(); });
        shortcut(getRootPane(), "control shift EQUALS", () -> { zoomPct[0] = Math.min(500, zoomPct[0] + 10); applyZoom.run(); });
        shortcut(getRootPane(), "control SUBTRACT", () -> { zoomPct[0] = Math.max(50, zoomPct[0] - 10); applyZoom.run(); });
        shortcut(getRootPane(), "control NUMPAD0", () -> { zoomPct[0] = 100; applyZoom.run(); });

        reload.run();
    }

    private void showNotepadFindDialog(JTextArea area, String[] lastQuery, boolean[] lastMatchCase, boolean[] lastDown) {
        JDialog dlg = new JDialog(this, "查找", false);
        JPanel p = panel(new GridBagLayout(), BAR);
        p.setBorder(new EmptyBorder(px(12), px(14), px(12), px(14)));
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(px(4), px(4), px(4), px(4));
        c.fill = GridBagConstraints.HORIZONTAL;

        JTextField queryField = field(new JTextField(lastQuery[0], 22));
        JCheckBox matchCase = new JCheckBox("区分大小写(C)", lastMatchCase[0]);
        matchCase.setOpaque(false);
        JRadioButton upBtn = new JRadioButton("向上(U)", !lastDown[0]);
        JRadioButton downBtn = new JRadioButton("向下(D)", lastDown[0]);
        upBtn.setOpaque(false);
        downBtn.setOpaque(false);
        ButtonGroup dirGroup = new ButtonGroup();
        dirGroup.add(upBtn);
        dirGroup.add(downBtn);
        JPanel dirPanel = panel(new FlowLayout(FlowLayout.LEFT, px(6), 0), BAR);
        dirPanel.setBorder(BorderFactory.createTitledBorder(BorderFactory.createLineBorder(RULE), "方向"));
        dirPanel.add(upBtn);
        dirPanel.add(downBtn);

        JButton nextBtn = dialogButton("查找下一个(F)", () -> {
            lastQuery[0] = queryField.getText();
            lastMatchCase[0] = matchCase.isSelected();
            lastDown[0] = downBtn.isSelected();
            findInNotepad(area, lastQuery[0], lastMatchCase[0], lastDown[0], dlg);
        });
        JButton cancelBtn = dialogButton("取消", dlg::dispose);

        c.gridx = 0; c.gridy = 0; p.add(new JLabel("查找内容(N):"), c);
        c.gridx = 1; c.gridy = 0; c.weightx = 1; p.add(queryField, c);
        c.gridx = 2; c.gridy = 0; c.weightx = 0; p.add(nextBtn, c);
        c.gridx = 0; c.gridy = 1; c.gridwidth = 1; p.add(matchCase, c);
        c.gridx = 1; c.gridy = 1; p.add(dirPanel, c);
        c.gridx = 2; c.gridy = 1; c.anchor = GridBagConstraints.NORTH; p.add(cancelBtn, c);

        dlg.setContentPane(p);
        dlg.getRootPane().setDefaultButton(nextBtn);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.setResizable(false);
        dlg.pack();
        dlg.setIconImages(windowIcons(FIND));
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
        queryField.requestFocusInWindow();
        queryField.selectAll();
    }

    private static void findInNotepad(JTextArea area, String query, boolean matchCase, boolean down, Component parent) {
        if (query == null || query.isEmpty()) return;
        String text = matchCase ? area.getText() : area.getText().toLowerCase(Locale.ROOT);
        String needle = matchCase ? query : query.toLowerCase(Locale.ROOT);
        int idx;
        if (down) {
            int start = area.getSelectionEnd();
            idx = text.indexOf(needle, start);
        } else {
            int start = Math.max(0, area.getSelectionStart() - 1);
            idx = text.lastIndexOf(needle, start);
        }
        if (idx >= 0) {
            area.requestFocusInWindow();
            area.select(idx, idx + query.length());
        } else {
            JOptionPane.showMessageDialog(parent, "找不到“" + query + "”。", "记事本", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private static JLabel notepadCell(String text, int width) {
        JLabel l = new JLabel(text);
        l.setForeground(MUTED);
        l.setFont(FONT.deriveFont(fontSize(12f)));
        l.setPreferredSize(new Dimension(px(width), px(20)));
        l.setBorder(BorderFactory.createCompoundBorder(
                new MatteBorder(0, 1, 0, 0, RULE),
                new EmptyBorder(0, px(8), 0, px(6))));
        return l;
    }

    private static String detectEol(byte[] bytes) {
        int limit = Math.min(bytes.length, 64 * 1024);
        boolean crlf = false, lf = false, cr = false;
        for (int i = 0; i < limit; i++) {
            if (bytes[i] == '\r') {
                if (i + 1 < limit && bytes[i + 1] == '\n') { crlf = true; i++; }
                else cr = true;
            } else if (bytes[i] == '\n') {
                lf = true;
            }
        }
        if (crlf) return "CRLF";
        if (lf) return "LF";
        if (cr) return "CR";
        return "CRLF";
    }

    /** 仿 Typora 风格 Markdown 界面：中文菜单栏 + 可折叠“文件/大纲”侧边栏 + 无横向滚动条阅读区 + 主题切换 + 极简底部栏。 */
    private void loadMarkdownView(byte[] bytes, boolean canWrite, SaveCallback remoteSave) {
        boolean editable = canWrite && remoteSave != null;
        setBaseTitle(fileName + (editable ? "" : "（只读）"));
        Charset[] currentCs = {PreviewParsers.detectCharset(bytes)};
        String[] eol = {detectEol(bytes)};
        String[] theme = {"github"};
        boolean[] suppressingDirty = {false};
        boolean[] sourceMode = {false};
        boolean[] sidebarOpen = {true};
        boolean[] outlineTab = {true};
        int[] zoomPct = {100};
        int baseFontPx = px(14);
        String[] lastQuery = {""};
        boolean[] lastMatchCase = {false};
        boolean[] lastDown = {true};
        byte[][] savedBytes = {bytes};

        JTextArea textArea = new JTextArea();
        textArea.setEditable(editable);
        textArea.setFont(monoFont(baseFontPx));
        textArea.setBorder(new EmptyBorder(px(20), px(34), px(28), px(34)));
        textArea.setLineWrap(true);
        textArea.setWrapStyleWord(true);
        javax.swing.undo.UndoManager undo = new javax.swing.undo.UndoManager();
        textArea.getDocument().addUndoableEditListener(e -> {
            if (!suppressingDirty[0]) undo.addEdit(e.getEdit());
        });
        JScrollPane textScroll = scroll(textArea);
        textScroll.setBorder(BorderFactory.createEmptyBorder());
        textScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        JEditorPane htmlPane = createHtmlPane("");
        htmlPane.setBorder(BorderFactory.createEmptyBorder());
        JScrollPane htmlScroll = scroll(htmlPane);
        htmlScroll.setBorder(BorderFactory.createEmptyBorder());
        htmlScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        JPanel contentArea = panel(new BorderLayout(), PAPER);
        contentArea.add(htmlScroll, BorderLayout.CENTER);

        // 左侧可折叠 Typora 侧边栏（文件 | 大纲）
        JPanel sideTabs = panel(new GridLayout(1, 2), new Color(0xf6f6f6));
        JButton filesTabBtn = new JButton("文件");
        JButton outlineTabBtn = new JButton("大纲");
        for (JButton tb : new JButton[]{filesTabBtn, outlineTabBtn}) {
            tb.setUI(new javax.swing.plaf.basic.BasicButtonUI());
            tb.setOpaque(false);
            tb.setContentAreaFilled(false);
            tb.setFocusPainted(false);
            tb.setFont(FONT.deriveFont(fontSize(13f)));
            handCursor(tb);
        }
        sideTabs.add(filesTabBtn);
        sideTabs.add(outlineTabBtn);

        JPanel outlineList = new TrackWidthPanel();
        outlineList.setLayout(new BoxLayout(outlineList, BoxLayout.Y_AXIS));
        JScrollPane outlineScroll = scroll(outlineList);
        outlineScroll.setBorder(BorderFactory.createEmptyBorder());
        outlineScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        JPanel filesCard = panel(new BorderLayout(0, px(3)), new Color(0xe8e8e8));
        filesCard.setBorder(new EmptyBorder(px(10), px(12), px(10), px(12)));
        JLabel cardMeta = new JLabel(formatFileSize(fileSize));
        cardMeta.setFont(FONT.deriveFont(fontSize(11f)));
        JLabel cardName = new JLabel(fileName);
        cardName.setFont(FONT.deriveFont(Font.BOLD, fontSize(13f)));
        JLabel cardSnippet = new JLabel();
        cardSnippet.setFont(FONT.deriveFont(fontSize(11.5f)));
        filesCard.add(cardMeta, BorderLayout.NORTH);
        filesCard.add(cardName, BorderLayout.CENTER);
        filesCard.add(cardSnippet, BorderLayout.SOUTH);
        filesCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, px(84)));
        filesCard.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel filesList = new TrackWidthPanel();
        filesList.setLayout(new BoxLayout(filesList, BoxLayout.Y_AXIS));
        filesList.add(filesCard);
        filesList.add(Box.createVerticalGlue());
        JScrollPane filesScroll = scroll(filesList);
        filesScroll.setBorder(BorderFactory.createEmptyBorder());
        filesScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        CardLayout sideCards = new CardLayout();
        JPanel sideBody = new JPanel(sideCards);
        sideBody.add(filesScroll, "FILES");
        sideBody.add(outlineScroll, "OUTLINE");

        JPanel sidebar = panel(new BorderLayout(), new Color(0xf6f6f6));
        sidebar.add(sideTabs, BorderLayout.NORTH);
        sidebar.add(sideBody, BorderLayout.CENTER);
        sidebar.setPreferredSize(new Dimension(px(236), px(400)));
        sidebar.setMinimumSize(new Dimension(px(180), px(100)));

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, contentArea);
        splitPane.setDividerSize(1);
        splitPane.setResizeWeight(0);
        splitPane.setBorder(BorderFactory.createEmptyBorder());
        splitPane.setContinuousLayout(true);
        splitPane.setDividerLocation(px(236));

        // 主题配色表（GitHub / Newsprint / Pixyll / Night）
        Color[] themeColors = new Color[8]; // 0:bg 1:fg 2:sideBg 3:sideFg 4:border 5:hover 6:muted 7:srcBg
        Runnable loadThemeColors = () -> {
            if ("night".equals(theme[0])) {
                themeColors[0] = new Color(0x282c34);
                themeColors[1] = new Color(0xc8ced8);
                themeColors[2] = new Color(0x21252b);
                themeColors[3] = new Color(0xbac0ca);
                themeColors[4] = new Color(0x3a3f4b);
                themeColors[5] = new Color(0x2c313a);
                themeColors[6] = new Color(0x8a919e);
                themeColors[7] = new Color(0x21252b);
            } else if ("newsprint".equals(theme[0])) {
                themeColors[0] = new Color(0xf3f2ee);
                themeColors[1] = new Color(0x1f0909);
                themeColors[2] = new Color(0xeae8e1);
                themeColors[3] = new Color(0x3b352d);
                themeColors[4] = new Color(0xd6d2c7);
                themeColors[5] = new Color(0xe0ddd4);
                themeColors[6] = new Color(0x6e685f);
                themeColors[7] = new Color(0xefede6);
            } else if ("pixyll".equals(theme[0])) {
                themeColors[0] = Color.WHITE;
                themeColors[1] = new Color(0x222222);
                themeColors[2] = new Color(0xf8f8f8);
                themeColors[3] = new Color(0x333333);
                themeColors[4] = new Color(0xe2e2e2);
                themeColors[5] = new Color(0xededed);
                themeColors[6] = new Color(0x777777);
                themeColors[7] = new Color(0xfafafa);
            } else {
                themeColors[0] = Color.WHITE;
                themeColors[1] = new Color(0x24292f);
                themeColors[2] = new Color(0xf7f7f7);
                themeColors[3] = new Color(0x333333);
                themeColors[4] = new Color(0xe5e5e5);
                themeColors[5] = new Color(0xebebeb);
                themeColors[6] = new Color(0x777777);
                themeColors[7] = new Color(0xfafafa);
            }
        };

        Runnable syncSideTabStyle = () -> {
            Color line = themeColors[4];
            Color activeFg = themeColors[1];
            Color idleFg = themeColors[6];
            filesTabBtn.setFont(FONT.deriveFont(outlineTab[0] ? Font.PLAIN : Font.BOLD, fontSize(14f)));
            outlineTabBtn.setFont(FONT.deriveFont(outlineTab[0] ? Font.BOLD : Font.PLAIN, fontSize(14f)));
            filesTabBtn.setForeground(outlineTab[0] ? idleFg : activeFg);
            outlineTabBtn.setForeground(outlineTab[0] ? activeFg : idleFg);
            filesTabBtn.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(0, 0, outlineTab[0] ? 1 : 2, 0, outlineTab[0] ? line : activeFg),
                    new EmptyBorder(px(8), px(6), px(7), px(6))));
            outlineTabBtn.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(0, 0, outlineTab[0] ? 2 : 1, 0, outlineTab[0] ? activeFg : line),
                    new EmptyBorder(px(8), px(6), px(7), px(6))));
            sideCards.show(sideBody, outlineTab[0] ? "OUTLINE" : "FILES");
        };

        // 底部极简栏：左侧 < 侧边栏切换 + </> 源码切换 + 未保存蓝点，右侧 编码 + 词/字符数
        JButton sideToggle = new JButton("‹");
        sideToggle.setUI(new javax.swing.plaf.basic.BasicButtonUI());
        sideToggle.setOpaque(true);
        sideToggle.setFocusPainted(false);
        sideToggle.setFont(FONT.deriveFont(Font.BOLD, fontSize(14f)));
        sideToggle.setToolTipText("显示/隐藏侧边栏 (Ctrl+Shift+L)");
        sideToggle.setBorder(new EmptyBorder(px(1), px(7), px(1), px(7)));
        handCursor(sideToggle);

        JToggleButton sourceToggle = new JToggleButton("</>");
        sourceToggle.setUI(new javax.swing.plaf.basic.BasicToggleButtonUI());
        sourceToggle.setOpaque(true);
        sourceToggle.setFocusPainted(false);
        sourceToggle.setFont(monoFont(px(12)));
        sourceToggle.setToolTipText("源代码模式 (Ctrl+/)");
        handCursor(sourceToggle);

        JLabel dirtyDot = new JLabel(dotIcon(px(7), new Color(0x0078d7)));
        dirtyDot.setVisible(false);
        dirtyListeners.add(dirtyDot::setVisible);

        JLabel infoRight = new JLabel();
        infoRight.setFont(FONT.deriveFont(fontSize(12f)));

        JPanel footLeft = panel(new FlowLayout(FlowLayout.LEFT, px(6), 0), null);
        footLeft.add(sideToggle);
        footLeft.add(sourceToggle);
        footLeft.add(dirtyDot);

        JMenuBar menuBar = new JMenuBar();
        menuBar.setUI(new javax.swing.plaf.basic.BasicMenuBarUI());
        menuBar.setOpaque(true);

        Runnable syncFooterColors = () -> {
            Color bg = themeColors[0];
            Color line = themeColors[4];
            Color fg = themeColors[6];
            foot.setBackground(bg);
            foot.setBorder(BorderFactory.createCompoundBorder(
                    new MatteBorder(1, 0, 0, 0, line),
                    new EmptyBorder(px(3), px(8), px(3), px(12))));
            infoRight.setForeground(fg);
            sideToggle.setBackground(bg);
            sideToggle.setForeground(fg);
            sideToggle.setText(sidebarOpen[0] ? "‹" : "›");
            boolean sel = sourceToggle.isSelected();
            sourceToggle.setBackground(sel ? themeColors[5] : bg);
            sourceToggle.setForeground(sel ? themeColors[1] : fg);
            sourceToggle.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(line),
                    new EmptyBorder(px(1), px(6), px(1), px(6))));
        };
        sourceToggle.addChangeListener(e -> syncFooterColors.run());

        foot.removeAll();
        foot.add(footLeft, BorderLayout.WEST);
        foot.add(infoRight, BorderLayout.EAST);

        Runnable[] jumpLineHolder = new Runnable[1];
        int[] targetLine = {0};
        jumpLineHolder[0] = () -> {
            try {
                int start = textArea.getLineStartOffset(Math.max(0, Math.min(targetLine[0], textArea.getLineCount() - 1)));
                textArea.setCaretPosition(start);
                textArea.requestFocusInWindow();
            } catch (Exception ignored) {}
        };

        int[] selectedOutlineIdx = {-1};
        List<JButton> outlineButtons = new ArrayList<>();
        List<Integer> outlineIndentPx = new ArrayList<>();
        Runnable syncOutlineSelection = () -> {
            for (int i = 0; i < outlineButtons.size(); i++) {
                JButton btn = outlineButtons.get(i);
                boolean isSel = (i == selectedOutlineIdx[0]);
                int indent = outlineIndentPx.get(i);
                btn.setBackground(isSel ? themeColors[5] : themeColors[2]);
                btn.setForeground(isSel ? themeColors[1] : themeColors[6]);
                btn.setFont(FONT.deriveFont(isSel ? Font.BOLD : Font.PLAIN, fontSize(isSel ? 14.5f : 14f)));
                if (isSel) {
                    btn.setBorder(BorderFactory.createCompoundBorder(
                            new MatteBorder(0, Math.max(2, px(3)), 0, 0, BLUE),
                            new EmptyBorder(px(5), Math.max(px(4), indent - Math.max(2, px(3))), px(5), px(10))));
                } else {
                    btn.setBorder(new EmptyBorder(px(5), indent, px(5), px(10)));
                }
            }
            outlineList.repaint();
        };

        Runnable rebuildOutline = () -> {
            String md = textArea.getText();
            outlineList.removeAll();
            outlineButtons.clear();
            outlineIndentPx.clear();
            outlineList.setBackground(themeColors[2]);
            outlineScroll.getViewport().setBackground(themeColors[2]);
            List<PreviewParsers.MdHeading> headings = PreviewParsers.extractMarkdownHeadings(md);
            if (selectedOutlineIdx[0] >= headings.size()) {
                selectedOutlineIdx[0] = headings.isEmpty() ? -1 : 0;
            } else if (selectedOutlineIdx[0] < 0 && !headings.isEmpty()) {
                selectedOutlineIdx[0] = 0;
            }
            int minLevel = 6;
            for (PreviewParsers.MdHeading h : headings) minLevel = Math.min(minLevel, h.level);
            if (headings.isEmpty()) {
                JLabel emptyLbl = new JLabel("（无标题大纲）");
                emptyLbl.setForeground(themeColors[6]);
                emptyLbl.setFont(FONT.deriveFont(fontSize(13f)));
                emptyLbl.setBorder(new EmptyBorder(px(12), px(14), px(12), px(14)));
                outlineList.add(emptyLbl);
            } else {
                for (int i = 0; i < headings.size(); i++) {
                    final int idx = i;
                    PreviewParsers.MdHeading h = headings.get(i);
                    int indent = px(14 + Math.max(0, h.level - minLevel) * 14);
                    JButton hb = new JButton(h.text);
                    hb.setUI(new javax.swing.plaf.basic.BasicButtonUI());
                    hb.setHorizontalAlignment(SwingConstants.LEFT);
                    hb.setFocusPainted(false);
                    hb.setOpaque(true);
                    hb.setMaximumSize(new Dimension(Integer.MAX_VALUE, px(32)));
                    hb.setAlignmentX(Component.LEFT_ALIGNMENT);
                    hb.setToolTipText(h.text);
                    handCursor(hb);
                    hb.addMouseListener(new MouseAdapter() {
                        @Override public void mouseEntered(MouseEvent e) {
                            hb.setBackground(themeColors[5]);
                            if (idx != selectedOutlineIdx[0]) hb.setForeground(themeColors[3]);
                        }
                        @Override public void mouseExited(MouseEvent e) {
                            boolean isSel = (idx == selectedOutlineIdx[0]);
                            hb.setBackground(isSel ? themeColors[5] : themeColors[2]);
                            hb.setForeground(isSel ? themeColors[1] : themeColors[6]);
                        }
                    });
                    hb.addActionListener(e -> {
                        selectedOutlineIdx[0] = idx;
                        syncOutlineSelection.run();
                        if (sourceMode[0]) {
                            targetLine[0] = h.lineIndex;
                            jumpLineHolder[0].run();
                        } else {
                            htmlPane.scrollToReference(h.anchor);
                        }
                    });
                    outlineButtons.add(hb);
                    outlineIndentPx.add(indent);
                    outlineList.add(hb);
                }
                syncOutlineSelection.run();
            }
            outlineList.add(Box.createVerticalGlue());
            outlineList.revalidate();
            outlineList.repaint();

            // 同步“文件”卡片摘要（去除 Markdown 图片/链接/标记符号）
            StringBuilder snippet = new StringBuilder();
            for (String ln : md.replace("\r\n", "\n").split("\n")) {
                String t = ln.trim()
                        .replaceAll("^#+\\s*", "")
                        .replaceAll("\\[!\\[[^\\]]*\\]\\([^)]*\\)\\]\\([^)]*\\)", "")
                        .replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", "")
                        .replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1")
                        .replaceAll("[`*_~>]", "")
                        .trim();
                if (!t.isEmpty() && !t.startsWith("---") && !t.startsWith("```")) {
                    if (snippet.length() > 0) snippet.append(" ");
                    snippet.append(t);
                    if (snippet.length() > 42) break;
                }
            }
            String s = snippet.toString();
            if (s.length() > 42) s = s.substring(0, 42) + "…";
            cardSnippet.setText(s);
            cardMeta.setForeground(themeColors[6]);
            cardName.setForeground(themeColors[1]);
            cardSnippet.setForeground(themeColors[6]);
            cardSnippet.setToolTipText(fileName);
            filesCard.setBackground(themeColors[5]);
            filesList.setBackground(themeColors[2]);
            filesScroll.getViewport().setBackground(themeColors[2]);
        };

        // 点击文档内部 #anchor 链接平滑跳转到对应标题
        htmlPane.addHyperlinkListener(e -> {
            if (e.getEventType() == javax.swing.event.HyperlinkEvent.EventType.ACTIVATED) {
                String desc = e.getDescription();
                if (desc != null && desc.startsWith("#") && desc.length() > 1) {
                    htmlPane.scrollToReference(desc.substring(1));
                }
            }
        });

        Runnable updateCounts = () -> {
            String content = textArea.getText();
            int chars = content.length();
            int words = content.trim().isEmpty() ? 0 : content.trim().split("\\s+").length;
            infoRight.setText(currentCs[0].name() + "    " + words + " 词    " + chars + " 字符");
        };

        Runnable renderPreview = () -> {
            int sz = Math.max(9, Math.round(14 * zoomPct[0] / 100f));
            htmlPane.setBackground(themeColors[0]);
            htmlScroll.getViewport().setBackground(themeColors[0]);
            htmlPane.setText(PreviewParsers.markdownToHtml(textArea.getText(), theme[0], sz));
            htmlPane.setCaretPosition(0);
            htmlPane.revalidate();
            htmlPane.repaint();
        };

        Runnable applyTheme = () -> {
            loadThemeColors.run();
            menuBar.setOpaque(true);
            menuBar.setBackground(themeColors[0]);
            menuBar.setBorder(new MatteBorder(0, 0, 1, 0, themeColors[4]));
            for (int i = 0; i < menuBar.getMenuCount(); i++) {
                JMenu m = menuBar.getMenu(i);
                if (m != null) {
                    m.setOpaque(false);
                    m.setBackground(themeColors[0]);
                    m.setForeground(themeColors[1]);
                }
            }
            menuBar.revalidate();
            menuBar.repaint();
            sidebar.setBackground(themeColors[2]);
            sideTabs.setBackground(themeColors[2]);
            sideBody.setBackground(themeColors[2]);
            splitPane.setBackground(themeColors[4]);
            textArea.setBackground(themeColors[7]);
            textArea.setForeground(themeColors[1]);
            textArea.setCaretColor(themeColors[1]);
            textScroll.getViewport().setBackground(themeColors[7]);
            contentArea.setBackground(sourceMode[0] ? themeColors[7] : themeColors[0]);
            syncSideTabStyle.run();
            syncFooterColors.run();
            rebuildOutline.run();
            if (!sourceMode[0]) renderPreview.run();
        };

        Runnable updateSidebarLayout = () -> {
            body.removeAll();
            if (sidebarOpen[0]) {
                splitPane.setLeftComponent(sidebar);
                splitPane.setRightComponent(contentArea);
                splitPane.setDividerLocation(px(236));
                body.add(splitPane, BorderLayout.CENTER);
            } else {
                body.add(contentArea, BorderLayout.CENTER);
            }
            syncFooterColors.run();
            body.revalidate();
            body.repaint();
        };

        Runnable switchMode = () -> {
            boolean toSource = sourceToggle.isSelected();
            sourceMode[0] = toSource;
            contentArea.removeAll();
            if (toSource) {
                contentArea.setBackground(themeColors[7]);
                contentArea.add(textScroll, BorderLayout.CENTER);
                textArea.requestFocusInWindow();
            } else {
                contentArea.setBackground(themeColors[0]);
                renderPreview.run();
                rebuildOutline.run();
                contentArea.add(htmlScroll, BorderLayout.CENTER);
            }
            contentArea.revalidate();
            contentArea.repaint();
            syncFooterColors.run();
            updateCounts.run();
        };

        filesTabBtn.addActionListener(e -> { outlineTab[0] = false; syncSideTabStyle.run(); });
        outlineTabBtn.addActionListener(e -> { outlineTab[0] = true; syncSideTabStyle.run(); });
        sideToggle.addActionListener(e -> { sidebarOpen[0] = !sidebarOpen[0]; updateSidebarLayout.run(); });
        sourceToggle.addActionListener(e -> switchMode.run());

        // 渲染视图下双击直接进入源码编辑（仅可写时）
        if (editable) {
            htmlPane.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                        sourceToggle.setSelected(true);
                        switchMode.run();
                    }
                }
            });
        }

        Runnable loadFromBytes = () -> {
            suppressingDirty[0] = true;
            textArea.setText(PreviewParsers.decodeText(savedBytes[0], currentCs[0]));
            textArea.setCaretPosition(0);
            suppressingDirty[0] = false;
            undo.discardAllEdits();
            setDirty(false);
            rebuildOutline.run();
            if (!sourceMode[0]) renderPreview.run();
            updateCounts.run();
        };

        textArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void changed() {
                if (suppressingDirty[0] || !editable) return;
                setDirty(true);
                updateCounts.run();
            }
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { changed(); }
        });

        // 段落/格式快捷插入辅助（自动切到源码模式，仅可写时启用）
        java.util.function.BiConsumer<String, String> wrapSelection = (prefix, suffix) -> {
            if (!editable) return;
            if (!sourceMode[0]) { sourceToggle.setSelected(true); switchMode.run(); }
            String sel = textArea.getSelectedText();
            if (sel == null) sel = "";
            int start = textArea.getSelectionStart();
            textArea.replaceSelection(prefix + sel + suffix);
            textArea.setSelectionStart(start + prefix.length());
            textArea.setSelectionEnd(start + prefix.length() + sel.length());
            textArea.requestFocusInWindow();
        };
        java.util.function.Consumer<String> prefixLine = prefix -> {
            if (!editable) return;
            if (!sourceMode[0]) { sourceToggle.setSelected(true); switchMode.run(); }
            try {
                int line = textArea.getLineOfOffset(textArea.getCaretPosition());
                int start = textArea.getLineStartOffset(line);
                textArea.getDocument().insertString(start, prefix, null);
                textArea.requestFocusInWindow();
            } catch (Exception ignored) {}
        };

        // 完整中文 Typora 菜单栏：文件 / 编辑 / 段落 / 格式 / 视图 / 主题 / 帮助
        JMenu fileMenu = new JMenu("文件(F)");
        fileMenu.setMnemonic('F');
        if (editable) {
            JMenuItem saveItem = new JMenuItem("保存(S)");
            saveItem.setAccelerator(KeyStroke.getKeyStroke("control S"));
            this.triggerSave = () -> {
                String content = textArea.getText();
                if ("CRLF".equals(eol[0])) content = content.replace("\r\n", "\n").replace("\n", "\r\n");
                byte[] out = content.getBytes(currentCs[0]);
                performRemoteSave(remoteSave, out, () -> {
                    savedBytes[0] = out;
                    updateCounts.run();
                    rebuildOutline.run();
                });
            };
            saveItem.addActionListener(e -> runSave(null));
            saveItem.setEnabled(false);
            dirtyListeners.add(saveItem::setEnabled);
            fileMenu.add(saveItem);
        }
        if (saveAsAction != null) {
            JMenuItem saveAsItem = new JMenuItem("另存为(A)…");
            saveAsItem.addActionListener(e -> saveAs());
            fileMenu.add(saveAsItem);
        }
        if (externalOpenAction != null && isExternalAllowed(ext)) {
            JMenuItem extItem = new JMenuItem("用系统程序打开");
            extItem.addActionListener(e -> externalOpenAction.run());
            fileMenu.add(extItem);
        }
        fileMenu.addSeparator();
        JMenuItem closeItem = new JMenuItem("关闭(W)");
        closeItem.setAccelerator(KeyStroke.getKeyStroke("control W"));
        closeItem.addActionListener(e -> requestClose());
        fileMenu.add(closeItem);

        JMenu editMenu = new JMenu("编辑(E)");
        editMenu.setMnemonic('E');
        if (editable) {
            JMenuItem undoItem = new JMenuItem("撤销(U)");
            undoItem.setAccelerator(KeyStroke.getKeyStroke("control Z"));
            undoItem.addActionListener(e -> { if (undo.canUndo()) undo.undo(); });
            JMenuItem redoItem = new JMenuItem("重做(Y)");
            redoItem.setAccelerator(KeyStroke.getKeyStroke("control Y"));
            redoItem.addActionListener(e -> { if (undo.canRedo()) undo.redo(); });
            editMenu.add(undoItem);
            editMenu.add(redoItem);
            editMenu.addSeparator();
            JMenuItem cutItem = new JMenuItem("剪切(T)");
            cutItem.setAccelerator(KeyStroke.getKeyStroke("control X"));
            cutItem.addActionListener(e -> textArea.cut());
            editMenu.add(cutItem);
        }
        JMenuItem copyItem = new JMenuItem("复制(C)");
        copyItem.setAccelerator(KeyStroke.getKeyStroke("control C"));
        copyItem.addActionListener(e -> { if (sourceMode[0]) textArea.copy(); else htmlPane.copy(); });
        editMenu.add(copyItem);
        if (editable) {
            JMenuItem pasteItem = new JMenuItem("粘贴(P)");
            pasteItem.setAccelerator(KeyStroke.getKeyStroke("control V"));
            pasteItem.addActionListener(e -> textArea.paste());
            editMenu.add(pasteItem);
        }
        editMenu.addSeparator();
        JMenuItem findItem = new JMenuItem("查找(F)…");
        findItem.setAccelerator(KeyStroke.getKeyStroke("control F"));
        findItem.addActionListener(e -> {
            if (!sourceMode[0]) { sourceToggle.setSelected(true); switchMode.run(); }
            showNotepadFindDialog(textArea, lastQuery, lastMatchCase, lastDown);
        });
        JMenuItem selectAllItem = new JMenuItem("全选(A)");
        selectAllItem.setAccelerator(KeyStroke.getKeyStroke("control A"));
        selectAllItem.addActionListener(e -> { if (sourceMode[0]) textArea.selectAll(); else htmlPane.selectAll(); });
        editMenu.add(findItem);
        editMenu.add(selectAllItem);

        JMenu paraMenu = new JMenu("段落(P)");
        paraMenu.setMnemonic('P');
        String[][] headingsMenu = {{"一级标题", "# "}, {"二级标题", "## "}, {"三级标题", "### "},
                {"四级标题", "#### "}, {"五级标题", "##### "}, {"六级标题", "###### "}};
        for (int i = 0; i < headingsMenu.length; i++) {
            final String pfx = headingsMenu[i][1];
            JMenuItem hi = new JMenuItem(headingsMenu[i][0]);
            hi.setAccelerator(KeyStroke.getKeyStroke("control " + (i + 1)));
            hi.setEnabled(editable);
            hi.addActionListener(e -> prefixLine.accept(pfx));
            paraMenu.add(hi);
        }
        paraMenu.addSeparator();
        String[][] blockItems = {{"引用", "> "}, {"无序列表", "- "}, {"有序列表", "1. "}, {"任务列表", "- [ ] "}};
        for (String[] bi : blockItems) {
            JMenuItem mi = new JMenuItem(bi[0]);
            mi.setEnabled(editable);
            mi.addActionListener(e -> prefixLine.accept(bi[1]));
            paraMenu.add(mi);
        }
        JMenuItem codeBlk = new JMenuItem("代码块");
        codeBlk.setEnabled(editable);
        codeBlk.addActionListener(e -> wrapSelection.accept("\n```\n", "\n```\n"));
        JMenuItem hrItem = new JMenuItem("水平分割线");
        hrItem.setEnabled(editable);
        hrItem.addActionListener(e -> wrapSelection.accept("\n---\n", ""));
        paraMenu.add(codeBlk);
        paraMenu.add(hrItem);

        JMenu fmtMenu = new JMenu("格式(O)");
        fmtMenu.setMnemonic('O');
        JMenuItem boldItem = new JMenuItem("加粗");
        boldItem.setAccelerator(KeyStroke.getKeyStroke("control B"));
        boldItem.setEnabled(editable);
        boldItem.addActionListener(e -> wrapSelection.accept("**", "**"));
        JMenuItem italicItem = new JMenuItem("斜体");
        italicItem.setAccelerator(KeyStroke.getKeyStroke("control I"));
        italicItem.setEnabled(editable);
        italicItem.addActionListener(e -> wrapSelection.accept("*", "*"));
        JMenuItem strikeItem = new JMenuItem("删除线");
        strikeItem.setEnabled(editable);
        strikeItem.addActionListener(e -> wrapSelection.accept("~~", "~~"));
        JMenuItem codeItem = new JMenuItem("行内代码");
        codeItem.setEnabled(editable);
        codeItem.addActionListener(e -> wrapSelection.accept("`", "`"));
        JMenuItem linkItem = new JMenuItem("超链接");
        linkItem.setEnabled(editable);
        linkItem.addActionListener(e -> wrapSelection.accept("[", "](https://)"));
        fmtMenu.add(boldItem);
        fmtMenu.add(italicItem);
        fmtMenu.add(strikeItem);
        fmtMenu.add(codeItem);
        fmtMenu.addSeparator();
        fmtMenu.add(linkItem);

        JMenu viewMenu = new JMenu("视图(V)");
        viewMenu.setMnemonic('V');
        JMenuItem toggleSideItem = new JMenuItem("显示/隐藏侧边栏");
        toggleSideItem.setAccelerator(KeyStroke.getKeyStroke("control shift L"));
        toggleSideItem.addActionListener(e -> { sidebarOpen[0] = !sidebarOpen[0]; updateSidebarLayout.run(); });
        JMenuItem showOutlineItem = new JMenuItem("大纲");
        showOutlineItem.addActionListener(e -> {
            sidebarOpen[0] = true; outlineTab[0] = true;
            syncSideTabStyle.run(); updateSidebarLayout.run();
        });
        JMenuItem showFilesItem = new JMenuItem("文件");
        showFilesItem.addActionListener(e -> {
            sidebarOpen[0] = true; outlineTab[0] = false;
            syncSideTabStyle.run(); updateSidebarLayout.run();
        });
        JMenuItem toggleSrcItem = new JMenuItem("源代码模式");
        toggleSrcItem.setAccelerator(KeyStroke.getKeyStroke("control SLASH"));
        toggleSrcItem.addActionListener(e -> { sourceToggle.setSelected(!sourceToggle.isSelected()); switchMode.run(); });
        viewMenu.add(toggleSideItem);
        viewMenu.add(showOutlineItem);
        viewMenu.add(showFilesItem);
        viewMenu.addSeparator();
        viewMenu.add(toggleSrcItem);
        viewMenu.addSeparator();

        Runnable applyZoom = () -> {
            int sz = Math.max(9, Math.round(baseFontPx * zoomPct[0] / 100f));
            textArea.setFont(monoFont(sz));
            if (!sourceMode[0]) renderPreview.run();
        };
        JMenu zoomMenu = new JMenu("缩放");
        JMenuItem zIn = new JMenuItem("放大");
        zIn.setAccelerator(KeyStroke.getKeyStroke("control EQUALS"));
        zIn.addActionListener(e -> { zoomPct[0] = Math.min(250, zoomPct[0] + 10); applyZoom.run(); });
        JMenuItem zOut = new JMenuItem("缩小");
        zOut.setAccelerator(KeyStroke.getKeyStroke("control MINUS"));
        zOut.addActionListener(e -> { zoomPct[0] = Math.max(60, zoomPct[0] - 10); applyZoom.run(); });
        JMenuItem zReset = new JMenuItem("实际大小");
        zReset.setAccelerator(KeyStroke.getKeyStroke("control 0"));
        zReset.addActionListener(e -> { zoomPct[0] = 100; applyZoom.run(); });
        zoomMenu.add(zIn); zoomMenu.add(zOut); zoomMenu.add(zReset);
        viewMenu.add(zoomMenu);

        JMenu encMenu = new JMenu("编码");
        ButtonGroup encGroup = new ButtonGroup();
        for (String csName : new String[]{"UTF-8", "GBK", "ISO-8859-1"}) {
            JRadioButtonMenuItem mi = new JRadioButtonMenuItem(csName, currentCs[0].name().equalsIgnoreCase(csName));
            mi.addActionListener(e -> {
                currentCs[0] = Charset.forName(csName);
                if (!dirty) loadFromBytes.run();
                else updateCounts.run();
            });
            encGroup.add(mi);
            encMenu.add(mi);
        }
        viewMenu.add(encMenu);

        JMenu themeMenu = new JMenu("主题(T)");
        themeMenu.setMnemonic('T');
        ButtonGroup themeGroup = new ButtonGroup();
        String[][] themes = {{"GitHub", "github"}, {"Newsprint（新闻纸）", "newsprint"},
                {"Pixyll（极简衬线）", "pixyll"}, {"Night（夜间深色）", "night"}};
        for (String[] th : themes) {
            JRadioButtonMenuItem ti = new JRadioButtonMenuItem(th[0], "github".equals(th[1]));
            ti.addActionListener(e -> { theme[0] = th[1]; applyTheme.run(); });
            themeGroup.add(ti);
            themeMenu.add(ti);
        }

        JMenu helpMenu = new JMenu("帮助(H)");
        helpMenu.setMnemonic('H');
        JMenuItem aboutItem = new JMenuItem("关于 FTP文件传输助手");
        aboutItem.addActionListener(e -> FTP.Util.AppInfo.showAbout(this, "客户端", ShellIcon.MARKDOWN));
        helpMenu.add(aboutItem);

        menuBar.add(fileMenu);
        menuBar.add(editMenu);
        menuBar.add(paraMenu);
        menuBar.add(fmtMenu);
        menuBar.add(viewMenu);
        menuBar.add(themeMenu);
        menuBar.add(helpMenu);
        setJMenuBar(menuBar);

        if (editable) shortcut(getRootPane(), "control S", () -> runSave(null));
        shortcut(getRootPane(), "control SLASH", () -> { sourceToggle.setSelected(!sourceToggle.isSelected()); switchMode.run(); });
        shortcut(getRootPane(), "control shift L", () -> { sidebarOpen[0] = !sidebarOpen[0]; updateSidebarLayout.run(); });

        loadThemeColors.run();
        loadFromBytes.run();
        sidebarOpen[0] = !PreviewParsers.extractMarkdownHeadings(textArea.getText()).isEmpty();
        updateSidebarLayout.run();
        switchMode.run();
        applyTheme.run();
    }

    private void loadDelimitedView(byte[] bytes, char delimiter, boolean canWrite, SaveCallback remoteSave) {
        boolean editable = canWrite && remoteSave != null;
        setBaseTitle(fileName + (editable ? "" : "（只读）"));
        Charset[] currentCs = {PreviewParsers.detectCharset(bytes)};
        byte[][] savedBytes = {bytes};
        boolean[] suppressing = {false};

        JComboBox<String> encBox = new JComboBox<>(new String[]{"UTF-8", "GBK", "ISO-8859-1"});
        encBox.setSelectedItem(currentCs[0].name().equalsIgnoreCase("GBK") ? "GBK"
                : currentCs[0].equals(StandardCharsets.ISO_8859_1) ? "ISO-8859-1" : "UTF-8");
        JToggleButton tableBtn = new JToggleButton("表格", true);
        JToggleButton rawBtn = new JToggleButton("源码", false);
        ButtonGroup bg = new ButtonGroup();
        bg.add(tableBtn);
        bg.add(rawBtn);
        styleToggle(tableBtn);
        styleToggle(rawBtn);

        JTextArea area = new JTextArea();
        area.setEditable(editable);
        area.setFont(monoFont(px(13)));
        area.setBorder(new EmptyBorder(px(10), px(14), px(10), px(14)));
        JScrollPane rawScroll = scroll(area);
        rawScroll.getViewport().setBackground(PAPER);

        JPanel leftBar = panel(new FlowLayout(FlowLayout.LEFT, px(6), 0), null);
        leftBar.add(tableBtn);
        leftBar.add(rawBtn);
        leftBar.add(new JLabel("编码"));
        leftBar.add(encBox);
        subBar.add(leftBar, BorderLayout.WEST);

        if (editable) {
            JButton saveBtn = winBtn("保存", () -> runSave(null));
            saveBtn.setEnabled(false);
            dirtyListeners.add(saveBtn::setEnabled);
            JPanel rightBar = panel(new FlowLayout(FlowLayout.RIGHT, px(6), 0), null);
            rightBar.add(saveBtn);
            subBar.add(rightBar, BorderLayout.EAST);
            this.triggerSave = () -> {
                byte[] out = area.getText().getBytes(currentCs[0]);
                performRemoteSave(remoteSave, out, () -> {
                    savedBytes[0] = out;
                    statusLeft.setText(currentCs[0].name() + "    已保存");
                });
            };
            shortcut(getRootPane(), "control S", () -> runSave(null));
            area.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                private void changed() { if (!suppressing[0]) setDirty(true); }
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { changed(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { changed(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            });
        }
        subBar.setVisible(true);

        Runnable reloadRaw = () -> {
            suppressing[0] = true;
            area.setText(PreviewParsers.decodeText(savedBytes[0], currentCs[0]));
            area.setCaretPosition(0);
            suppressing[0] = false;
            setDirty(false);
        };

        Runnable apply = () -> {
            String content = area.getText();
            body.removeAll();
            if (tableBtn.isSelected()) {
                PreviewParsers.SheetData sheet = PreviewParsers.parseDelimited(content, delimiter, fileName);
                body.add(buildSheetPanel(sheet), BorderLayout.CENTER);
                statusLeft.setText(currentCs[0].name() + "    " + sheet.rows.size() + " 行 × "
                        + sheet.headers.length + " 列" + (sheet.truncated ? "（已截断）" : ""));
            } else {
                body.add(rawScroll, BorderLayout.CENTER);
                statusLeft.setText(currentCs[0].name() + "    " + content.length() + " 字符");
            }
            body.revalidate();
            body.repaint();
        };
        encBox.addActionListener(e -> {
            currentCs[0] = Charset.forName(String.valueOf(encBox.getSelectedItem()));
            if (!dirty) reloadRaw.run();
            apply.run();
        });
        tableBtn.addActionListener(e -> apply.run());
        rawBtn.addActionListener(e -> apply.run());
        reloadRaw.run();
        apply.run();
    }

    /** DOCX 预览与可写模式下的轻量文本编辑（写回 word/document.xml 保留其余 ZIP 结构）。 */
    private void loadDocxView(String initialHtml, String initialEditable, boolean canWrite, SaveCallback remoteSave) {
        boolean editable = canWrite && remoteSave != null && tempFile != null;
        setBaseTitle(fileName + (editable ? "" : "（只读）"));
        JEditorPane htmlPane = createHtmlPane(initialHtml);
        JScrollPane htmlScroll = scroll(htmlPane);
        htmlScroll.setBorder(BorderFactory.createEmptyBorder());
        htmlScroll.getViewport().setBackground(PAPER);

        if (!editable) {
            body.add(htmlScroll, BorderLayout.CENTER);
            return;
        }

        JToggleButton previewBtn = new JToggleButton("预览", true);
        JToggleButton editBtn = new JToggleButton("编辑", false);
        ButtonGroup bg = new ButtonGroup();
        bg.add(previewBtn);
        bg.add(editBtn);
        styleToggle(previewBtn);
        styleToggle(editBtn);

        JButton saveBtn = winBtn("保存", () -> runSave(null));
        saveBtn.setEnabled(false);
        dirtyListeners.add(saveBtn::setEnabled);

        JTextArea editor = new JTextArea(initialEditable == null ? "" : initialEditable);
        editor.setBackground(new Color(0xfafafa));
        editor.setForeground(TEXT_COLOR);
        editor.setFont(monoFont(px(14)));
        editor.setBorder(new EmptyBorder(px(18), px(32), px(18), px(32)));
        editor.setLineWrap(true);
        editor.setWrapStyleWord(true);
        editor.setCaretPosition(0);
        JScrollPane editScroll = scroll(editor);
        editScroll.setBorder(BorderFactory.createEmptyBorder());
        editScroll.getViewport().setBackground(new Color(0xfafafa));

        editor.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void changed() { setDirty(true); }
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { changed(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { changed(); }
        });

        this.triggerSave = () -> {
            String text = editor.getText();
            try {
                byte[] newDocx = PreviewParsers.rebuildDocxBytes(tempFile, text);
                performRemoteSave(remoteSave, newDocx, () -> {
                    try {
                        Files.write(tempFile, newDocx);
                        htmlPane.setText(PreviewParsers.parseDocxToHtml(tempFile));
                        htmlPane.setCaretPosition(0);
                    } catch (Exception ignored) {}
                    statusLeft.setText("已保存");
                });
            } catch (IOException ex) {
                error(this, "保存失败，" + Util.describe(ex));
            }
        };
        shortcut(getRootPane(), "control S", () -> runSave(null));

        JPanel leftBar = panel(new FlowLayout(FlowLayout.LEFT, px(6), 0), null);
        leftBar.add(previewBtn);
        leftBar.add(editBtn);
        JPanel rightBar = panel(new FlowLayout(FlowLayout.RIGHT, px(6), 0), null);
        rightBar.add(saveBtn);
        subBar.add(leftBar, BorderLayout.WEST);
        subBar.add(rightBar, BorderLayout.EAST);
        subBar.setVisible(true);

        Runnable apply = () -> {
            body.removeAll();
            if (previewBtn.isSelected()) {
                if (dirty) {
                    htmlPane.setText(PreviewParsers.markdownToHtml(editor.getText()));
                    htmlPane.setCaretPosition(0);
                }
                body.add(htmlScroll, BorderLayout.CENTER);
            } else {
                body.add(editScroll, BorderLayout.CENTER);
                editor.requestFocusInWindow();
            }
            body.revalidate();
            body.repaint();
        };
        previewBtn.addActionListener(e -> apply.run());
        editBtn.addActionListener(e -> apply.run());
        apply.run();
    }

    /** 与 Windows 图片查看器一致的交互：滚轮缩放（以光标为中心）、双击适应/100%、拖拽平移、键盘快捷键。 */
    private void loadImageView(Image image, int imgW, int imgH) {
        final double[] scale = {-1}; // -1 表示适应窗口
        final double[] panX = {0};
        final double[] panY = {0};

        JPanel canvas = new JPanel() {
            private double currentScale() {
                return scale[0] < 0 ? fitScale(getWidth() - px(24), getHeight() - px(24), imgW, imgH) : scale[0];
            }
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(new Color(0xf0f2f5));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                double s = currentScale();
                int w = Math.max(1, (int) Math.round(imgW * s));
                int h = Math.max(1, (int) Math.round(imgH * s));
                clampPan(w, h, getWidth(), getHeight());
                int x = (int) Math.round((getWidth() - w) / 2.0 + panX[0]);
                int y = (int) Math.round((getHeight() - h) / 2.0 + panY[0]);
                g2.setColor(PAPER);
                g2.fillRect(x, y, w, h);
                g2.drawImage(image, x, y, w, h, this);
                g2.setColor(RULE);
                g2.drawRect(x, y, w, h);
                g2.dispose();
            }
            private void clampPan(int w, int h, int vw, int vh) {
                double maxX = Math.max(0, (w - vw) / 2.0);
                double maxY = Math.max(0, (h - vh) / 2.0);
                panX[0] = Math.max(-maxX, Math.min(maxX, panX[0]));
                panY[0] = Math.max(-maxY, Math.min(maxY, panY[0]));
            }
        };
        canvas.setFocusable(true);
        body.add(canvas, BorderLayout.CENTER);

        Runnable refreshStatus = () -> {
            double s = scale[0] < 0
                    ? fitScale(Math.max(100, canvas.getWidth() - px(24)),
                    Math.max(100, canvas.getHeight() - px(24)), imgW, imgH)
                    : scale[0];
            statusLeft.setText(imgW + " × " + imgH + "    " + Math.round(s * 100) + "%");
        };

        final boolean[] dragging = {false};
        java.util.function.BooleanSupplier isPannable = () -> {
            int cw = canvas.getWidth();
            int ch = canvas.getHeight();
            if (cw <= 0 || ch <= 0) return false;
            double s = scale[0] < 0 ? fitScale(cw - px(24), ch - px(24), imgW, imgH) : scale[0];
            return Math.round(imgW * s) > cw || Math.round(imgH * s) > ch;
        };
        Runnable updateCursor = () -> {
            if (!isPannable.getAsBoolean()) {
                canvas.setCursor(Cursor.getDefaultCursor());
            } else if (dragging[0]) {
                canvas.setCursor(grabbingCursor());
            } else {
                canvas.setCursor(grabCursor());
            }
        };

        // 以指定视图坐标为中心缩放
        java.util.function.BiConsumer<Double, Point> zoomTo = (nextScale, anchor) -> {
            int cw = Math.max(1, canvas.getWidth());
            int ch = Math.max(1, canvas.getHeight());
            double oldS = scale[0] < 0 ? fitScale(cw - px(24), ch - px(24), imgW, imgH) : scale[0];
            double newS = Math.max(0.05, Math.min(16.0, nextScale));
            double ax = anchor != null ? anchor.x : cw / 2.0;
            double ay = anchor != null ? anchor.y : ch / 2.0;
            double imgX = (ax - cw / 2.0 - panX[0]) / oldS;
            double imgY = (ay - ch / 2.0 - panY[0]) / oldS;
            scale[0] = newS;
            panX[0] = ax - cw / 2.0 - imgX * newS;
            panY[0] = ay - ch / 2.0 - imgY * newS;
            canvas.repaint();
            refreshStatus.run();
            updateCursor.run();
        };

        Runnable resetFit = () -> {
            scale[0] = -1;
            panX[0] = 0;
            panY[0] = 0;
            dragging[0] = false;
            canvas.repaint();
            refreshStatus.run();
            updateCursor.run();
        };

        // 鼠标滚轮缩放
        canvas.addMouseWheelListener(e -> {
            double oldS = scale[0] < 0
                    ? fitScale(Math.max(1, canvas.getWidth() - px(24)), Math.max(1, canvas.getHeight() - px(24)), imgW, imgH)
                    : scale[0];
            double factor = e.getWheelRotation() < 0 ? 1.18 : (1.0 / 1.18);
            zoomTo.accept(oldS * factor, e.getPoint());
        });

        // 鼠标拖拽平移 & 双击适应/100%（跨平台抓手光标）
        Point[] dragStart = {null};
        double[] panStart = {0, 0};
        canvas.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                updateCursor.run();
            }
            @Override public void mouseExited(MouseEvent e) {
                if (!dragging[0]) canvas.setCursor(Cursor.getDefaultCursor());
            }
            @Override public void mousePressed(MouseEvent e) {
                canvas.requestFocusInWindow();
                if (SwingUtilities.isLeftMouseButton(e)) {
                    dragStart[0] = e.getPoint();
                    panStart[0] = panX[0];
                    panStart[1] = panY[0];
                    dragging[0] = isPannable.getAsBoolean();
                    updateCursor.run();
                }
            }
            @Override public void mouseReleased(MouseEvent e) {
                dragStart[0] = null;
                dragging[0] = false;
                updateCursor.run();
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    if (scale[0] < 0) zoomTo.accept(1.0, e.getPoint());
                    else resetFit.run();
                }
            }
        });
        canvas.addMouseMotionListener(new MouseMotionAdapter() {
            @Override public void mouseMoved(MouseEvent e) {
                updateCursor.run();
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (dragStart[0] == null || !dragging[0]) return;
                panX[0] = panStart[0] + (e.getX() - dragStart[0].x);
                panY[0] = panStart[1] + (e.getY() - dragStart[0].y);
                canvas.repaint();
            }
        });
        canvas.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                canvas.repaint();
                refreshStatus.run();
                updateCursor.run();
            }
        });

        // 键盘快捷操作：Ctrl+加/减/+/=/-、Ctrl+0 适应、Ctrl+1 100%、方向键平移
        Runnable zoomIn = () -> {
            double oldS = scale[0] < 0 ? fitScale(canvas.getWidth() - px(24), canvas.getHeight() - px(24), imgW, imgH) : scale[0];
            zoomTo.accept(oldS * 1.25, null);
        };
        Runnable zoomOut = () -> {
            double oldS = scale[0] < 0 ? fitScale(canvas.getWidth() - px(24), canvas.getHeight() - px(24), imgW, imgH) : scale[0];
            zoomTo.accept(oldS / 1.25, null);
        };
        JRootPane rp = getRootPane();
        for (String key : new String[]{"control EQUALS", "control shift EQUALS", "control ADD", "PLUS", "EQUALS", "ADD"}) shortcut(rp, key, zoomIn);
        for (String key : new String[]{"control MINUS", "control SUBTRACT", "MINUS", "SUBTRACT"}) shortcut(rp, key, zoomOut);
        shortcut(rp, "control 0", resetFit);
        shortcut(rp, "control NUMPAD0", resetFit);
        shortcut(rp, "control 1", () -> zoomTo.accept(1.0, null));
        int step = px(48);
        shortcut(rp, "LEFT", () -> { panX[0] += step; canvas.repaint(); });
        shortcut(rp, "RIGHT", () -> { panX[0] -= step; canvas.repaint(); });
        shortcut(rp, "UP", () -> { panY[0] += step; canvas.repaint(); });
        shortcut(rp, "DOWN", () -> { panY[0] -= step; canvas.repaint(); });

        SwingUtilities.invokeLater(() -> {
            refreshStatus.run();
            updateCursor.run();
        });
    }

    private void loadSlidesView(List<PreviewParsers.SlideData> slides) {
        int[] idx = {0};
        JEditorPane pane = createHtmlPane("");
        JScrollPane paneScroll = scroll(pane);
        paneScroll.getViewport().setBackground(PAPER);

        JTextArea notesArea = new JTextArea();
        notesArea.setEditable(false);
        notesArea.setLineWrap(true);
        notesArea.setWrapStyleWord(true);
        notesArea.setBackground(BAR);
        notesArea.setForeground(MUTED);
        notesArea.setBorder(new EmptyBorder(px(8), px(12), px(8), px(12)));
        JScrollPane notesScroll = scroll(notesArea);
        notesScroll.setPreferredSize(new Dimension(px(200), px(96)));
        notesScroll.setBorder(new MatteBorder(1, 0, 0, 0, RULE));

        JButton prev = winBtn("上一页", null);
        JButton next = winBtn("下一页", null);
        JLabel counter = new JLabel();
        JCheckBox showNotes = new JCheckBox("备注", false);
        showNotes.setOpaque(false);

        JPanel nav = panel(new FlowLayout(FlowLayout.LEFT, px(8), 0), null);
        nav.add(prev);
        nav.add(counter);
        nav.add(next);
        nav.add(showNotes);
        subBar.add(nav, BorderLayout.WEST);
        subBar.setVisible(true);

        JPanel content = panel(new BorderLayout(), PAPER);
        content.add(paneScroll, BorderLayout.CENTER);
        body.add(content, BorderLayout.CENTER);

        Runnable render = () -> {
            PreviewParsers.SlideData s = slides.get(idx[0]);
            pane.setText(s.html);
            pane.setCaretPosition(0);
            counter.setText((idx[0] + 1) + " / " + slides.size());
            prev.setEnabled(idx[0] > 0);
            next.setEnabled(idx[0] < slides.size() - 1);
            showNotes.setEnabled(!s.notes.isEmpty());
            content.remove(notesScroll);
            if (showNotes.isSelected() && !s.notes.isEmpty()) {
                notesArea.setText(s.notes);
                notesArea.setCaretPosition(0);
                content.add(notesScroll, BorderLayout.SOUTH);
            }
            content.revalidate();
            content.repaint();
            statusLeft.setText("幻灯片 " + (idx[0] + 1) + " / " + slides.size() + "    " + s.title);
        };
        prev.addActionListener(e -> { if (idx[0] > 0) { idx[0]--; render.run(); } });
        next.addActionListener(e -> { if (idx[0] < slides.size() - 1) { idx[0]++; render.run(); } });
        showNotes.addActionListener(e -> render.run());
        shortcut(getRootPane(), "LEFT", () -> { if (prev.isEnabled()) prev.doClick(); });
        shortcut(getRootPane(), "RIGHT", () -> { if (next.isEnabled()) next.doClick(); });
        render.run();
    }

    private static JPanel buildSheetPanel(PreviewParsers.SheetData sheet) {
        AbstractTableModel tm = new AbstractTableModel() {
            @Override public int getRowCount() { return sheet.rows.size(); }
            @Override public int getColumnCount() { return sheet.headers.length + 1; }
            @Override public String getColumnName(int col) {
                return col == 0 ? "" : sheet.headers[col - 1];
            }
            @Override public Object getValueAt(int row, int col) {
                if (col == 0) return row + 1;
                String[] r = sheet.rows.get(row);
                return (col - 1 < r.length) ? r[col - 1] : "";
            }
        };
        JTable t = new JTable(tm);
        t.setFont(FONT);
        t.setRowHeight(px(24));
        t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        t.setGridColor(RULE);
        t.setShowGrid(true);
        t.setBackground(PAPER);
        t.setForeground(TEXT_COLOR);
        t.setSelectionBackground(SELECT);
        t.setSelectionForeground(TEXT_COLOR);
        t.getTableHeader().setBackground(BAR);
        t.getTableHeader().setForeground(TEXT_COLOR);
        t.getTableHeader().setReorderingAllowed(false);
        t.getColumnModel().getColumn(0).setPreferredWidth(px(44));
        t.getColumnModel().getColumn(0).setCellRenderer(new Cells() {
            @Override public Component getTableCellRendererComponent(JTable tbl, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(tbl, v, s, f, r, c);
                setHorizontalAlignment(SwingConstants.CENTER);
                setBackground(BAR);
                setForeground(MUTED);
                return this;
            }
        });
        FontMetrics fm = t.getFontMetrics(FONT);
        int sampleRows = Math.min(sheet.rows.size(), 60);
        for (int c = 1; c < t.getColumnCount(); c++) {
            int maxW = fm.stringWidth(t.getColumnName(c)) + px(24);
            for (int r = 0; r < sampleRows; r++) {
                String val = String.valueOf(tm.getValueAt(r, c));
                maxW = Math.max(maxW, fm.stringWidth(val) + px(20));
            }
            TableColumn col = t.getColumnModel().getColumn(c);
            col.setPreferredWidth(Math.max(px(72), Math.min(px(300), maxW)));
        }
        JPanel wrap = panel(new BorderLayout(), PAPER);
        JScrollPane sp = scroll(t);
        sp.getViewport().setBackground(PAPER);
        wrap.add(sp, BorderLayout.CENTER);
        return wrap;
    }

    private static final class TrackWidthPanel extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return px(24); }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return px(96); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private static JEditorPane createHtmlPane(String html) {
        JEditorPane pane = new JEditorPane() {
            @Override public boolean getScrollableTracksViewportWidth() {
                return true;
            }
        };
        pane.setContentType("text/html; charset=UTF-8");
        pane.setEditable(false);
        pane.setBackground(PAPER);
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        pane.setFont(FONT);
        pane.setText(html);
        pane.setCaretPosition(0);
        return pane;
    }

    private void saveAs() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("另存为");
        chooser.setSelectedFile(new File(fileName));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File dest = chooser.getSelectedFile();
        if (dest.exists() && !confirm(this, "确认替换", "“" + dest.getName() + "”已存在，要替换它吗？")) return;
        try {
            if (tempFile != null && Files.isRegularFile(tempFile)) {
                Files.copy(tempFile, dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } else if (saveAsAction != null) {
                saveAsAction.accept(dest);
            }
        } catch (IOException ex) {
            error(this, "保存失败，" + Util.describe(ex));
        }
    }

    private static JButton winBtn(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setUI(new javax.swing.plaf.basic.BasicButtonUI());
        b.setOpaque(true);
        b.setFont(FONT);
        b.setFocusPainted(false);
        b.setBackground(PAPER);
        b.setForeground(TEXT_COLOR);
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(RULE),
                new EmptyBorder(px(3), px(11), px(3), px(11))));
        handCursor(b);
        b.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                if (b.isEnabled()) b.setBackground(HOVER);
            }
            @Override public void mouseExited(MouseEvent e) {
                b.setBackground(PAPER);
            }
        });
        if (action != null) b.addActionListener(e -> action.run());
        return b;
    }

    private static void styleToggle(JToggleButton b) {
        b.setUI(new javax.swing.plaf.basic.BasicToggleButtonUI());
        b.setOpaque(true);
        b.setFont(FONT);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(RULE),
                new EmptyBorder(px(2), px(10), px(2), px(10))));
        handCursor(b);
        Runnable sync = () -> {
            b.setBackground(b.isSelected() ? SELECT : PAPER);
            b.setForeground(b.isSelected() ? BADGE_FG : TEXT_COLOR);
        };
        b.addChangeListener(e -> sync.run());
        sync.run();
    }

    private static Font monoFont(int size) {
        for (String name : new String[]{"Noto Sans Mono CJK SC", "Microsoft YaHei Mono", "Sarasa Mono SC",
                "WenQuanYi Micro Hei Mono", "PingFang SC", "Microsoft YaHei UI", "Microsoft YaHei",
                "Noto Sans CJK SC", Font.MONOSPACED}) {
            Font f = new Font(name, Font.PLAIN, size);
            if ((name.equalsIgnoreCase(f.getFamily(Locale.ENGLISH)) || name.equals(Font.MONOSPACED))
                    && f.canDisplay('中')) {
                return f;
            }
        }
        if (FONT != null && FONT.canDisplay('中')) {
            return FONT.deriveFont(Font.PLAIN, size);
        }
        return new Font(Font.MONOSPACED, Font.PLAIN, size);
    }

    private static double fitScale(int maxW, int maxH, int imgW, int imgH) {
        if (imgW <= 0 || imgH <= 0) return 1.0;
        double sx = (double) Math.max(1, maxW) / imgW;
        double sy = (double) Math.max(1, maxH) / imgH;
        return Math.min(1.0, Math.min(sx, sy));
    }

    private static Cursor cachedGrabCursor;
    private static Cursor cachedGrabbingCursor;

    private static Cursor grabCursor() {
        if (cachedGrabCursor == null) cachedGrabCursor = createHandCursor(false);
        return cachedGrabCursor;
    }

    private static Cursor grabbingCursor() {
        if (cachedGrabbingCursor == null) cachedGrabbingCursor = createHandCursor(true);
        return cachedGrabbingCursor;
    }

    /** 绘制跨平台统一的张开手（grab）/握拳抓手（grabbing）光标，兼容 Ubuntu / Windows / macOS。 */
    private static Cursor createHandCursor(boolean closed) {
        try {
            Toolkit tk = Toolkit.getDefaultToolkit();
            Dimension best = tk.getBestCursorSize(32, 32);
            if (best.width <= 0 || best.height <= 0) {
                return Cursor.getPredefinedCursor(closed ? Cursor.MOVE_CURSOR : Cursor.HAND_CURSOR);
            }
            int cw = best.width;
            int ch = best.height;
            BufferedImage img = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            double sx = cw / 32.0;
            double sy = ch / 32.0;
            g.scale(sx, sy);

            Color outline = new Color(0x1a1a1a);
            Color fill = Color.WHITE;
            java.awt.geom.Area hand = new java.awt.geom.Area();
            if (!closed) {
                // 张开的五指抓手
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(9.5, 13.5, 13.5, 12.0, 7.5, 7.5)));
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(9.5, 6.0, 3.6, 11.0, 3.6, 3.6)));
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(13.2, 4.0, 3.7, 12.5, 3.7, 3.7)));
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(17.0, 5.2, 3.6, 11.5, 3.6, 3.6)));
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(20.6, 8.2, 3.3, 9.5, 3.3, 3.3)));
                java.awt.geom.AffineTransform old = g.getTransform();
                java.awt.geom.RoundRectangle2D.Double thumb = new java.awt.geom.RoundRectangle2D.Double(4.6, 14.0, 4.0, 8.5, 4.0, 4.0);
                java.awt.geom.AffineTransform rot = java.awt.geom.AffineTransform.getRotateInstance(Math.toRadians(-38), 7.5, 19.0);
                hand.add(new java.awt.geom.Area(rot.createTransformedShape(thumb)));
                g.setTransform(old);
            } else {
                // 握紧拖拽的抓手
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(9.5, 13.5, 14.2, 11.2, 7.5, 7.5)));
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(9.5, 10.2, 3.7, 6.5, 3.5, 3.5)));
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(13.1, 9.2, 3.8, 7.5, 3.5, 3.5)));
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(16.8, 9.8, 3.7, 7.0, 3.5, 3.5)));
                hand.add(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(20.4, 11.2, 3.4, 6.2, 3.2, 3.2)));
                java.awt.geom.RoundRectangle2D.Double thumb = new java.awt.geom.RoundRectangle2D.Double(6.8, 15.2, 5.2, 4.0, 3.6, 3.6);
                hand.add(new java.awt.geom.Area(thumb));
            }

            // 先描深色外轮廓再填纯白，在浅色和深色图片上都清晰可见
            g.setColor(outline);
            g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(hand);
            g.setColor(fill);
            g.fill(hand);

            // 指缝细节线
            g.setColor(new Color(0x2a2a2a));
            g.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (!closed) {
                g.drawLine(13, 10, 13, 15);
                g.drawLine(17, 9, 17, 15);
                g.drawLine(21, 11, 21, 15);
            } else {
                g.drawLine(13, 12, 13, 16);
                g.drawLine(17, 11, 17, 16);
                g.drawLine(20, 12, 20, 16);
            }
            g.dispose();

            int hx = Math.max(0, Math.min(cw - 1, cw / 2));
            int hy = Math.max(0, Math.min(ch - 1, ch / 2));
            return tk.createCustomCursor(img, new Point(hx, hy), closed ? "ftp-grabbing" : "ftp-grab");
        } catch (Exception e) {
            return Cursor.getPredefinedCursor(closed ? Cursor.MOVE_CURSOR : Cursor.HAND_CURSOR);
        }
    }

    private static String formatFileSize(long size) {
        if (size < 0) return "-";
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format("%.1f KB", size / 1024.0);
        return String.format("%.2f MB", size / (1024.0 * 1024.0));
    }
}
