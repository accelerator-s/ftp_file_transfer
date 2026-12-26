package FTP.Util;

import javax.swing.*;
import javax.swing.event.CaretListener;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Linux（Ubuntu Wayland / X11）全局中文输入法桥接。
 * 在 XWayland 下 OpenJDK XIM 无法连接 Fcitx5 / IBus 时，
 * 通过 D-Bus（ime_bridge.py）为所有可编辑的非密码文本输入控件提供原生候选窗与中文输入。
 */
final class LinuxImeBridge {
    private static final Pattern EVENT_PAT = Pattern.compile("\"event\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ID_PAT = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Pattern ACCEPTED_PAT = Pattern.compile("\"accepted\"\\s*:\\s*(true|false)");
    private static final Pattern COMMIT_PAT = Pattern.compile("\"commit\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern TEXT_PAT = Pattern.compile("\"text\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");

    private static volatile boolean installed;
    private static LinuxImeBridge instance;

    private final Process process;
    private final BufferedWriter stdin;
    private final Path tempDir;
    private final AtomicInteger seq = new AtomicInteger(1);
    private final ConcurrentHashMap<Integer, CompletableFuture<KeyResult>> pending = new ConcurrentHashMap<>();
    private final CaretListener caretListener = e -> updateCursorAsync();

    private volatile boolean active = true;
    private JTextComponent activeTarget;
    private Rectangle lastCursorRect;
    private boolean consumeNextTyped;
    private long lastConsumedPressedWhen = -1L;

    private static final class KeyResult {
        final boolean accepted;
        final String commit;
        KeyResult(boolean accepted, String commit) {
            this.accepted = accepted;
            this.commit = commit == null ? "" : commit;
        }
    }

    private LinuxImeBridge(Process process, BufferedWriter stdin, Path tempDir) {
        this.process = process;
        this.stdin = stdin;
        this.tempDir = tempDir;
    }

    static synchronized void install() {
        if (installed) return;
        installed = true;
        String os = System.getProperty("os.name", "");
        if (!os.startsWith("Linux") || GraphicsEnvironment.isHeadless()) return;
        if ("false".equalsIgnoreCase(System.getProperty("ftp.linux.imeBridge"))) return;

        // X11 下若回退到内置 XIM，优先使用 on-the-spot。
        if (System.getProperty("java.awt.im.style") == null) {
            System.setProperty("java.awt.im.style", "on-the-spot");
        }

        // 先检测系统原生 XIM 是否已可用；仅在原生 XIM 不可用时（如 Ubuntu Wayland + Fcitx5/IBus）启用桥接。
        if (!shouldEnableBridge()) return;

        try {
            LinuxImeBridge bridge = startBridge();
            if (bridge == null) return;
            instance = bridge;
            bridge.attachToFocusManager();
            try {
                Runtime.getRuntime().addShutdownHook(new Thread(bridge::shutdown, "ftp-ime-cleanup"));
            } catch (IllegalStateException ignored) {}
        } catch (Exception ignored) {
            // 桥接不可用时静默回退到 JVM 默认输入法。
        }
    }

    private static boolean shouldEnableBridge() {
        String force = System.getProperty("ftp.linux.imeBridge");
        if ("true".equalsIgnoreCase(force)) return true;
        // Wayland 会话下 OpenJDK XWayland XIM 经常无法挂载 Fcitx5/IBus，直接探测 D-Bus。
        String wayland = System.getenv("WAYLAND_DISPLAY");
        String sessionType = System.getenv("XDG_SESSION_TYPE");
        if ((wayland != null && !wayland.isEmpty()) || "wayland".equalsIgnoreCase(sessionType)) {
            return true;
        }
        // X11 下若未设置 XMODIFIERS，或与运行中 Fcitx5/IBus 不一致，也启用桥接。
        String xmod = System.getenv("XMODIFIERS");
        return xmod == null || xmod.trim().isEmpty() || xmod.contains("ibus") || xmod.contains("fcitx");
    }

    private static LinuxImeBridge startBridge() throws Exception {
        Path dir = Files.createTempDirectory("ftp-ime-");
        Path script = dir.resolve("ime_bridge.py");
        copyResource("/linux/ime_bridge.py", "static/linux/ime_bridge.py", script);

        ProcessBuilder pb = new ProcessBuilder("python3", script.toString());
        pb.redirectErrorStream(false);
        Process proc = pb.start();

        BufferedReader stdout = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(proc.getOutputStream(), StandardCharsets.UTF_8));

        final String[] firstLine = new String[1];
        Thread wait = new Thread(() -> {
            try {
                firstLine[0] = stdout.readLine();
            } catch (IOException ignored) {}
        }, "ftp-ime-wait");
        wait.setDaemon(true);
        wait.start();
        wait.join(2500);
        if (wait.isAlive() || firstLine[0] == null || !firstLine[0].contains("\"ready\"")) {
            proc.destroyForcibly();
            deleteDir(dir);
            return null;
        }

        LinuxImeBridge bridge = new LinuxImeBridge(proc, writer, dir);
        Thread reader = new Thread(() -> bridge.readLoop(stdout), "ftp-ime-events");
        reader.setDaemon(true);
        reader.start();
        return bridge;
    }

    private static void copyResource(String resourcePath, String fileFallback, Path target) throws IOException {
        try (InputStream in = LinuxImeBridge.class.getResourceAsStream(resourcePath)) {
            if (in != null) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                return;
            }
        }
        Path fallback = Paths.get(fileFallback);
        if (Files.isRegularFile(fallback)) {
            Files.copy(fallback, target, StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        throw new FileNotFoundException("找不到资源：" + resourcePath);
    }

    private void attachToFocusManager() {
        KeyboardFocusManager kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        kfm.addPropertyChangeListener("focusOwner", evt -> {
            Object next = evt.getNewValue();
            SwingUtilities.invokeLater(() -> updateFocusTarget(next instanceof Component ? (Component) next : null));
        });
        kfm.addKeyEventDispatcher(this::dispatchKey);
        Component current = kfm.getFocusOwner();
        if (current != null) updateFocusTarget(current);
    }

    private static boolean isEligible(Component c) {
        if (!(c instanceof JTextComponent)) return false;
        if (c instanceof JPasswordField) return false;
        JTextComponent tc = (JTextComponent) c;
        return tc.isEditable() && tc.isEnabled() && tc.isShowing();
    }

    private void updateFocusTarget(Component next) {
        JTextComponent nextTc = isEligible(next) ? (JTextComponent) next : null;
        if (nextTc == activeTarget) {
            if (nextTc != null) updateCursor(nextTc);
            return;
        }
        if (activeTarget != null) {
            activeTarget.removeCaretListener(caretListener);
            activeTarget = null;
            lastCursorRect = null;
            consumeNextTyped = false;
            send("{\"cmd\":\"focus_out\"}");
        }
        if (nextTc != null) {
            // 停用同一控件的原生 XIM，避免与 D-Bus 桥接双输入。
            nextTc.enableInputMethods(false);
            activeTarget = nextTc;
            nextTc.addCaretListener(caretListener);
            send("{\"cmd\":\"focus_in\"}");
            updateCursor(nextTc);
        }
    }

    private void updateCursorAsync() {
        final JTextComponent tc = activeTarget;
        if (tc == null) return;
        SwingUtilities.invokeLater(() -> {
            if (tc == activeTarget) updateCursor(tc);
        });
    }

    private void updateCursor(JTextComponent tc) {
        if (!active || !tc.isShowing()) return;
        try {
            int pos = Math.max(0, Math.min(tc.getCaretPosition(), tc.getDocument().getLength()));
            Rectangle caret = tc.modelToView(pos);
            Point origin = tc.getLocationOnScreen();
            if (caret == null || origin == null) return;
            double scale = 1.0;
            GraphicsConfiguration gc = tc.getGraphicsConfiguration();
            if (gc != null && gc.getDefaultTransform() != null) {
                scale = Math.max(1.0, gc.getDefaultTransform().getScaleX());
            }
            int x = origin.x + caret.x;
            int y = origin.y + caret.y;
            int w = Math.max(2, caret.width);
            int h = Math.max(16, caret.height);
            Rectangle cur = new Rectangle(x, y, w, h);
            if (cur.equals(lastCursorRect)) return;
            lastCursorRect = cur;
            send("{\"cmd\":\"cursor\",\"x\":" + x + ",\"y\":" + y + ",\"w\":" + w + ",\"h\":" + h
                    + ",\"scale\":" + String.format(java.util.Locale.ROOT, "%.2f", scale) + "}");
        } catch (Exception ignored) {}
    }

    private boolean dispatchKey(KeyEvent e) {
        if (!active) return false;
        Component src = e.getComponent();
        JTextComponent tc = activeTarget;
        if (tc == null || !isEligible(tc) || src != tc) {
            if (e.getID() == KeyEvent.KEY_PRESSED && isEligible(src)) {
                updateFocusTarget(src);
                tc = activeTarget;
            } else {
                return false;
            }
        }
        if (tc == null) return false;

        int id = e.getID();
        int vk = e.getKeyCode();

        if (id == KeyEvent.KEY_TYPED) {
            if (consumeNextTyped) {
                // 只吞掉与上一次被输入法接管的 KEY_PRESSED 对应的 KEY_TYPED。
                if (lastConsumedPressedWhen < 0 || Math.abs(e.getWhen() - lastConsumedPressedWhen) <= 100) {
                    consumeNextTyped = false;
                    return true;
                }
                consumeNextTyped = false;
            }
            return false;
        }

        if (id != KeyEvent.KEY_PRESSED && id != KeyEvent.KEY_RELEASED) return false;

        boolean isRelease = id == KeyEvent.KEY_RELEASED;
        boolean pureModifier = vk == KeyEvent.VK_SHIFT || vk == KeyEvent.VK_CONTROL
                || vk == KeyEvent.VK_ALT || vk == KeyEvent.VK_META;

        int mods = e.getModifiersEx();
        boolean ctrl = (mods & KeyEvent.CTRL_DOWN_MASK) != 0;
        boolean alt = (mods & KeyEvent.ALT_DOWN_MASK) != 0;
        boolean meta = (mods & KeyEvent.META_DOWN_MASK) != 0;

        // 保留应用快捷键（Ctrl+C/V/X/A/Z/Y/S/F/W/SLASH 等），仅放行 Ctrl+Space / Super+Space 切换输入法。
        if (!pureModifier && (ctrl || alt || meta)) {
            boolean toggleSpace = vk == KeyEvent.VK_SPACE && (ctrl || meta) && !alt;
            if (!toggleSpace) {
                return false;
            }
        }

        int keyval = toKeysym(e);
        if (keyval == 0) return false;
        int state = toX11State(mods);

        if (!isRelease) updateCursor(tc);

        // 纯修饰键也同步给输入法（支持 Shift / Ctrl+Shift 切换中英文），但不吞掉事件本身。
        if (pureModifier) {
            sendKeyAsync(keyval, state, isRelease, e.getWhen());
            return false;
        }

        KeyResult res = sendKeySync(keyval, state, isRelease, e.getWhen());
        if (res == null) return false;

        if (!res.commit.isEmpty()) {
            commitText(res.commit);
        }
        if (res.accepted) {
            if (!isRelease) {
                consumeNextTyped = true;
                lastConsumedPressedWhen = e.getWhen();
            }
            return true;
        }
        if (!isRelease) {
            consumeNextTyped = false;
        }
        return false;
    }

    private void commitText(String text) {
        if (text == null || text.isEmpty()) return;
        JTextComponent tc = activeTarget;
        if (tc == null || !isEligible(tc)) return;
        tc.replaceSelection(text);
        updateCursor(tc);
    }

    private void sendKeyAsync(int keyval, int state, boolean release, long when) {
        int id = seq.getAndIncrement();
        send("{\"cmd\":\"key\",\"id\":" + id + ",\"keyval\":" + keyval
                + ",\"keycode\":0,\"state\":" + state + ",\"release\":" + release
                + ",\"time\":" + (when & 0xFFFFFFFFL) + "}");
    }

    private KeyResult sendKeySync(int keyval, int state, boolean release, long when) {
        int id = seq.getAndIncrement();
        CompletableFuture<KeyResult> fut = new CompletableFuture<>();
        pending.put(id, fut);
        String msg = "{\"cmd\":\"key\",\"id\":" + id + ",\"keyval\":" + keyval
                + ",\"keycode\":0,\"state\":" + state + ",\"release\":" + release
                + ",\"time\":" + (when & 0xFFFFFFFFL) + "}";
        if (!send(msg)) {
            pending.remove(id);
            return null;
        }
        try {
            return fut.get(250, TimeUnit.MILLISECONDS);
        } catch (Exception ex) {
            pending.remove(id);
            return null;
        }
    }

    private synchronized boolean send(String jsonLine) {
        if (!active) return false;
        try {
            stdin.write(jsonLine);
            stdin.write('\n');
            stdin.flush();
            return true;
        } catch (IOException ex) {
            active = false;
            return false;
        }
    }

    private void readLoop(BufferedReader reader) {
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher em = EVENT_PAT.matcher(line);
                if (!em.find()) continue;
                String event = em.group(1);
                if ("key_result".equals(event)) {
                    Matcher im = ID_PAT.matcher(line);
                    if (!im.find()) continue;
                    int id = Integer.parseInt(im.group(1));
                    Matcher am = ACCEPTED_PAT.matcher(line);
                    boolean accepted = am.find() && "true".equals(am.group(1));
                    Matcher cm = COMMIT_PAT.matcher(line);
                    String commit = cm.find() ? unescapeJson(cm.group(1)) : "";
                    CompletableFuture<KeyResult> fut = pending.remove(id);
                    if (fut != null) fut.complete(new KeyResult(accepted, commit));
                } else if ("commit".equals(event)) {
                    Matcher tm = TEXT_PAT.matcher(line);
                    if (tm.find()) {
                        String text = unescapeJson(tm.group(1));
                        if (!text.isEmpty()) {
                            SwingUtilities.invokeLater(() -> commitText(text));
                        }
                    }
                }
            }
        } catch (IOException ignored) {
        } finally {
            active = false;
            for (CompletableFuture<KeyResult> fut : pending.values()) {
                fut.cancel(false);
            }
            pending.clear();
        }
    }

    private static int toX11State(int modsEx) {
        int st = 0;
        if ((modsEx & KeyEvent.SHIFT_DOWN_MASK) != 0) st |= 1;
        if ((modsEx & KeyEvent.CTRL_DOWN_MASK) != 0) st |= 4;
        if ((modsEx & KeyEvent.ALT_DOWN_MASK) != 0) st |= 8;
        if ((modsEx & KeyEvent.META_DOWN_MASK) != 0) st |= 64;
        return st;
    }

    private static int toKeysym(KeyEvent e) {
        int vk = e.getKeyCode();
        int loc = e.getKeyLocation();
        switch (vk) {
            case KeyEvent.VK_BACK_SPACE: return 0xff08;
            case KeyEvent.VK_TAB: return (e.getModifiersEx() & KeyEvent.SHIFT_DOWN_MASK) != 0 ? 0xfe20 : 0xff09;
            case KeyEvent.VK_ENTER: return 0xff0d;
            case KeyEvent.VK_ESCAPE: return 0xff1b;
            case KeyEvent.VK_DELETE: return 0xffff;
            case KeyEvent.VK_SPACE: return 0x0020;
            case KeyEvent.VK_HOME: return 0xff50;
            case KeyEvent.VK_LEFT: return 0xff51;
            case KeyEvent.VK_UP: return 0xff52;
            case KeyEvent.VK_RIGHT: return 0xff53;
            case KeyEvent.VK_DOWN: return 0xff54;
            case KeyEvent.VK_PAGE_UP: return 0xff55;
            case KeyEvent.VK_PAGE_DOWN: return 0xff56;
            case KeyEvent.VK_END: return 0xff57;
            case KeyEvent.VK_INSERT: return 0xff63;
            case KeyEvent.VK_SHIFT: return loc == KeyEvent.KEY_LOCATION_RIGHT ? 0xffe2 : 0xffe1;
            case KeyEvent.VK_CONTROL: return loc == KeyEvent.KEY_LOCATION_RIGHT ? 0xffe4 : 0xffe3;
            case KeyEvent.VK_ALT: return loc == KeyEvent.KEY_LOCATION_RIGHT ? 0xffea : 0xffe9;
            case KeyEvent.VK_META: return loc == KeyEvent.KEY_LOCATION_RIGHT ? 0xffec : 0xffeb;
            case KeyEvent.VK_CAPS_LOCK: return 0xffe5;
            default: break;
        }
        char ch = e.getKeyChar();
        if (ch >= 0x20 && ch <= 0x7e) {
            return ch;
        }
        if (vk >= KeyEvent.VK_A && vk <= KeyEvent.VK_Z) {
            boolean shift = (e.getModifiersEx() & KeyEvent.SHIFT_DOWN_MASK) != 0;
            return shift ? vk : (vk + 32);
        }
        if (vk >= KeyEvent.VK_0 && vk <= KeyEvent.VK_9) {
            return vk;
        }
        switch (vk) {
            case KeyEvent.VK_MINUS: return '-';
            case KeyEvent.VK_EQUALS: return '=';
            case KeyEvent.VK_OPEN_BRACKET: return '[';
            case KeyEvent.VK_CLOSE_BRACKET: return ']';
            case KeyEvent.VK_BACK_SLASH: return '\\';
            case KeyEvent.VK_SEMICOLON: return ';';
            case KeyEvent.VK_QUOTE: return '\'';
            case KeyEvent.VK_COMMA: return ',';
            case KeyEvent.VK_PERIOD: return '.';
            case KeyEvent.VK_SLASH: return '/';
            case KeyEvent.VK_BACK_QUOTE: return '`';
            default: return 0;
        }
    }

    private static String unescapeJson(String s) {
        if (s == null || s.indexOf('\\') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(++i);
                switch (next) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (i + 4 < s.length()) {
                            String hex = s.substring(i + 1, i + 5);
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                                i += 4;
                            } catch (NumberFormatException ex) {
                                sb.append("\\u").append(hex);
                                i += 4;
                            }
                        }
                        break;
                    default: sb.append(next); break;
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private void shutdown() {
        try {
            send("{\"cmd\":\"quit\"}");
        } catch (Exception ignored) {}
        active = false;
        try {
            if (!process.waitFor(400, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException ex) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        }
        deleteDir(tempDir);
    }

    private static void deleteDir(Path dir) {
        if (dir == null) return;
        try {
            if (Files.isDirectory(dir)) {
                try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                    });
                }
            }
        } catch (IOException ignored) {}
    }
}
