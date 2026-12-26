package FTP.Util;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Linux（Ubuntu GNOME / KDE 等）原生 StatusNotifierItem (SNI) 系统托盘桥接。
 * 直接向桌面环境提供原始 SVG 矢量图标，实现无损锐利与全透明背景，
 * 并通过 com.canonical.dbusmenu 提供原生 Wayland 弹出菜单。
 */
final class LinuxSniTray {
    private static final String[] SVG_FILES = {"server-running.svg", "server-stopped.svg", "client.svg"};
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Map<ShellIcon, String> ENABLED_ICON_PNG = new EnumMap<>(ShellIcon.class);
    private static final Map<ShellIcon, String> DISABLED_ICON_PNG = new EnumMap<>(ShellIcon.class);

    private final Supplier<List<TraySupport.MenuEntry>> menuSupplier;
    private final Runnable onActivate;
    private final String itemId;

    private Path tempDir;
    private Process process;
    private BufferedWriter stdin;
    private Thread readerThread;
    private Thread shutdownHook;
    private volatile boolean active;
    private volatile Map<Integer, Runnable> actionMap = Collections.emptyMap();
    private String lastMenuSignature = "";
    private String lastIconName = "";
    private String lastTooltip = "";

    LinuxSniTray(String itemId, Supplier<List<TraySupport.MenuEntry>> menuSupplier, Runnable onActivate) {
        this.itemId = itemId;
        this.menuSupplier = menuSupplier;
        this.onActivate = onActivate;
    }

    static String iconName(ShellIcon icon) {
        if (icon == ShellIcon.TRAY_SERVER) return "server-running";
        if (icon == ShellIcon.TRAY_SERVER_STOPPED) return "server-stopped";
        return "client";
    }

    boolean install(ShellIcon initialIcon, String initialTooltip) {
        if (active) return true;
        Path dir = null;
        Process proc = null;
        try {
            dir = Files.createTempDirectory("ftp-tray-");
            for (String svg : SVG_FILES) {
                copyResource("/icons/" + svg, "static/icons/" + svg, dir.resolve(svg));
            }
            Path script = dir.resolve("sni_tray.py");
            copyResource("/linux/sni_tray.py", "static/linux/sni_tray.py", script);

            String title = firstLine(initialTooltip);
            String body = secondLine(initialTooltip);
            String initIcon = iconName(initialIcon);
            Path initMenuFile = dir.resolve("init-menu.json");
            List<TraySupport.MenuEntry> initEntries = menuSupplier.get();
            String initSig = initEntries == null ? "" : menuSignature(initEntries);
            Map<Integer, Runnable> initActions = new HashMap<>();
            String itemsJson = buildMenuItemsJson(initEntries, initActions);
            String initJson = "{\"body\":\"" + esc(body) + "\",\"items\":" + itemsJson + "}";
            Files.write(initMenuFile, initJson.getBytes(StandardCharsets.UTF_8));

            ProcessBuilder pb = new ProcessBuilder("python3", script.toString(),
                    itemId, dir.toString(), initIcon, title, initMenuFile.toString());
            pb.redirectErrorStream(false);
            proc = pb.start();

            BufferedReader stdout = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(proc.getOutputStream(), StandardCharsets.UTF_8));

            // 等待 D-Bus 注册完成信号，超时或异常则回退到 AWT SystemTray。
            final BufferedReader readyReader = stdout;
            final String[] firstLine = new String[1];
            Thread waitThread = new Thread(() -> {
                try {
                    firstLine[0] = readyReader.readLine();
                } catch (IOException ignored) {}
            }, "ftp-sni-wait");
            waitThread.setDaemon(true);
            waitThread.start();
            waitThread.join(2500);
            if (waitThread.isAlive() || firstLine[0] == null || !firstLine[0].contains("\"ready\"")) {
                proc.destroyForcibly();
                deleteDir(dir);
                return false;
            }

            this.tempDir = dir;
            this.process = proc;
            this.stdin = writer;
            this.active = true;
            this.lastIconName = initIcon;
            this.lastTooltip = initialTooltip == null ? "" : initialTooltip;
            this.lastMenuSignature = initSig;
            this.actionMap = initActions;

            final BufferedReader eventReader = stdout;
            readerThread = new Thread(() -> readLoop(eventReader), "ftp-sni-events");
            readerThread.setDaemon(true);
            readerThread.start();

            shutdownHook = new Thread(this::cleanup, "ftp-sni-cleanup");
            try {
                Runtime.getRuntime().addShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {}

            return true;
        } catch (Throwable ignored) {
            if (proc != null) proc.destroyForcibly();
            if (dir != null) deleteDir(dir);
            return false;
        }
    }

    boolean isActive() {
        return active && process != null && process.isAlive();
    }

    void setIcon(ShellIcon icon) {
        if (!isActive() || icon == null) return;
        String name = iconName(icon);
        if (name.equals(lastIconName)) return;
        lastIconName = name;
        sendJson("{\"cmd\":\"icon\",\"name\":\"" + esc(name) + "\"}");
    }

    void setTooltip(String tooltip) {
        if (!isActive()) return;
        String text = tooltip == null ? "" : tooltip;
        if (text.equals(lastTooltip)) return;
        lastTooltip = text;
        String title = firstLine(text);
        String body = secondLine(text);
        sendJson("{\"cmd\":\"tooltip\",\"title\":\"" + esc(title) + "\",\"body\":\"" + esc(body) + "\"}");
    }

    void notify(String title, String body) {
        if (!isActive()) return;
        sendJson("{\"cmd\":\"notify\",\"title\":\"" + esc(title) + "\",\"body\":\"" + esc(body) + "\"}");
    }

    void rebuildMenu() {
        rebuildMenu(false);
    }

    private void rebuildMenu(boolean force) {
        if (!isActive()) return;
        List<TraySupport.MenuEntry> entries = menuSupplier.get();
        if (entries == null) return;
        String sig = menuSignature(entries);
        if (!force && sig.equals(lastMenuSignature)) return;
        lastMenuSignature = sig;

        Map<Integer, Runnable> nextActions = new HashMap<>();
        String itemsJson = buildMenuItemsJson(entries, nextActions);
        actionMap = nextActions;
        sendJson("{\"cmd\":\"menu\",\"items\":" + itemsJson + "}");
    }

    private static String buildMenuItemsJson(List<TraySupport.MenuEntry> entries, Map<Integer, Runnable> nextActions) {
        StringBuilder sb = new StringBuilder();
        sb.append('[');
        if (entries != null) {
            int nextId = 1;
            for (int i = 0; i < entries.size(); i++) {
                TraySupport.MenuEntry e = entries.get(i);
                if (i > 0) sb.append(',');
                int id = nextId++;
                sb.append("{\"id\":").append(id);
                if (e.separator) {
                    sb.append(",\"separator\":true}");
                } else {
                    boolean enabled = e.enabled && !e.statusOnly;
                    sb.append(",\"text\":\"").append(esc(e.text)).append('"');
                    sb.append(",\"enabled\":").append(enabled);
                    if (e.icon != null) {
                        String b64 = iconPngBase64(e.icon, enabled);
                        if (b64 != null) {
                            sb.append(",\"icon_png\":\"").append(b64).append('"');
                        }
                    }
                    sb.append('}');
                    if (enabled && e.action != null) {
                        nextActions.put(id, e.action);
                    }
                }
            }
        }
        sb.append(']');
        return sb.toString();
    }

    void dispose() {
        if (shutdownHook != null) {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {}
            shutdownHook = null;
        }
        cleanup();
    }

    private synchronized void cleanup() {
        active = false;
        Process proc = process;
        BufferedWriter writer = stdin;
        Path dir = tempDir;
        process = null;
        stdin = null;
        tempDir = null;
        if (writer != null) {
            try {
                writer.write("{\"cmd\":\"quit\"}\n");
                writer.flush();
            } catch (IOException ignored) {}
            try {
                writer.close();
            } catch (IOException ignored) {}
        }
        if (proc != null) {
            try {
                if (!proc.waitFor(800, TimeUnit.MILLISECONDS)) {
                    proc.destroyForcibly();
                }
            } catch (InterruptedException ignored) {
                proc.destroyForcibly();
                Thread.currentThread().interrupt();
            }
        }
        if (dir != null) {
            deleteDir(dir);
        }
    }

    private synchronized void sendJson(String json) {
        if (stdin == null) return;
        try {
            stdin.write(json);
            stdin.write('\n');
            stdin.flush();
        } catch (IOException ex) {
            active = false;
        }
    }

    private void readLoop(BufferedReader reader) {
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains("\"activate\"")) {
                    SwingUtilities.invokeLater(onActivate);
                } else if (line.contains("\"about\"")) {
                    SwingUtilities.invokeLater(() -> rebuildMenu(false));
                } else if (line.contains("\"click\"")) {
                    Matcher m = ID_PATTERN.matcher(line);
                    if (m.find()) {
                        int id = Integer.parseInt(m.group(1));
                        Runnable action = actionMap.get(id);
                        if (action != null) {
                            SwingUtilities.invokeLater(action);
                        }
                    }
                }
            }
        } catch (IOException ignored) {
        } finally {
            active = false;
        }
    }

    private static synchronized String iconPngBase64(ShellIcon icon, boolean enabled) {
        Map<ShellIcon, String> cache = enabled ? ENABLED_ICON_PNG : DISABLED_ICON_PNG;
        String cached = cache.get(icon);
        if (cached != null) return cached;
        try {
            BufferedImage img = icon.iconImage(32);
            if (!enabled) {
                Image gray = GrayFilter.createDisabledImage(img);
                BufferedImage copy = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = copy.createGraphics();
                g.drawImage(gray, 0, 0, 32, 32, null);
                g.dispose();
                img = copy;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            String b64 = Base64.getEncoder().encodeToString(out.toByteArray());
            cache.put(icon, b64);
            return b64;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String menuSignature(List<TraySupport.MenuEntry> entries) {
        StringBuilder sb = new StringBuilder();
        for (TraySupport.MenuEntry e : entries) {
            sb.append(e.separator ? '-' : e.statusOnly ? 'S' : e.enabled ? 'E' : 'D')
              .append(e.icon == null ? '_' : e.icon.name())
              .append(':')
              .append(e.text)
              .append('\n');
        }
        return sb.toString();
    }

    private static void copyResource(String resourcePath, String devFallbackPath, Path dest) throws IOException {
        try (InputStream in = LinuxSniTray.class.getResourceAsStream(resourcePath)) {
            if (in != null) {
                Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                return;
            }
        }
        Path dev = Paths.get(devFallbackPath);
        if (Files.isRegularFile(dev)) {
            Files.copy(dev, dest, StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        throw new FileNotFoundException("Missing tray resource: " + resourcePath);
    }

    private static void deleteDir(Path dir) {
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int idx = s.indexOf('\n');
        return idx < 0 ? s : s.substring(0, idx);
    }

    private static String secondLine(String s) {
        if (s == null) return "";
        int idx = s.indexOf('\n');
        return idx < 0 ? "" : s.substring(idx + 1).replace('\n', ' ');
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"': sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }
}
