package FTP.Client;

import FTP.Util.SecurityUtil;
import org.apache.commons.net.ftp.*;
import org.apache.commons.net.io.CopyStreamAdapter;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.IntConsumer;

/** 图形客户端的单个 FTP 会话。所有调用由窗口串行提交到后台。 */
final class RemoteFiles {
    private final FTPClient ftp;
    private volatile boolean canWrite;
    private volatile boolean canManageDirs;

    RemoteFiles(boolean tls) {
        if (tls) {
            FTPSClient ftps = new FTPSClient(false);
            ftps.setEndpointCheckingEnabled(true);
            try {
                String[] supportedProtocols = javax.net.ssl.SSLContext.getDefault()
                        .getSupportedSSLParameters().getProtocols();
                ftps.setEnabledProtocols(SecurityUtil.filterTlsProtocols(supportedProtocols, "TLSv1.2,TLSv1.3"));
                String[] supportedCiphers = javax.net.ssl.SSLContext.getDefault()
                        .getSupportedSSLParameters().getCipherSuites();
                ftps.setEnabledCipherSuites(SecurityUtil.filterCipherSuites(supportedCiphers));
            } catch (Exception ignored) {
                // 使用 JVM 默认安全参数
            }
            ftp = ftps;
        } else {
            ftp = new FTPClient();
        }
        ftp.setControlEncoding("UTF-8");
        ftp.setConnectTimeout(10000);
        ftp.setDefaultTimeout(30000);
        ftp.setDataTimeout(java.time.Duration.ofSeconds(30));
    }

    void connect(String host, int port, String name, String password, boolean passive) throws IOException {
        ftp.connect(host, port);
        require(FTPReply.isPositiveCompletion(ftp.getReplyCode()));
        if (ftp instanceof FTPSClient) {
            FTPSClient ftps = (FTPSClient) ftp;
            ftps.execPBSZ(0);
            ftps.execPROT("P");
        }
        require(ftp.login(name, password));
        require(ftp.setFileType(FTP.BINARY_FILE_TYPE));
        if (passive) ftp.enterLocalPassiveMode();
        else ftp.enterLocalActiveMode();
        readAccess();
    }

    private void readAccess() throws IOException {
        require(FTPReply.isPositiveCompletion(ftp.sendCommand("SITE", "ACCESS")));
        String access = ftp.getReplyString().trim();
        canManageDirs = access.equals("200 RW ADMIN");
        canWrite = canManageDirs || access.equals("200 RW");
    }

    boolean permits(boolean move, boolean directory) {
        return canWrite && (!(move || directory) || canManageDirs);
    }

    void checkAccess(boolean move, boolean directory) throws IOException {
        readAccess();
        if (!permits(move, directory)) throw new IOException("账号权限已改变，无法继续操作。");
    }

    boolean canWrite() {
        return canWrite;
    }

    boolean canManageDirs() {
        return canManageDirs;
    }

    private void require(boolean ok) throws IOException {
        if (!ok) {
            throw new IOException(formatReply(ftp.getReplyCode(), ftp.getReplyString()));
        }
    }

    static String formatReply(int code, String rawReply) {
        if (rawReply == null || rawReply.trim().isEmpty()) {
            return translateCode(code, "");
        }
        StringBuilder cleaned = new StringBuilder();
        for (String line : rawReply.split("\\r?\\n")) {
            String stripped = line.replaceFirst("^\\d{3}(?:[ -]+|$)", "").trim();
            if (!stripped.isEmpty()) {
                if (cleaned.length() > 0) cleaned.append(' ');
                cleaned.append(stripped);
            }
        }
        String text = cleaned.toString().trim();
        if (text.isEmpty()) {
            return translateCode(code, "");
        }
        // 含中文时直接返回服务端返回的友好文案（已去掉前置错误码）
        if (containsCjk(text)) {
            return text;
        }
        // 第三方英文 FTP 服务端的常见错误转为自然中文
        String translated = translateCode(code, text);
        return translated != null ? translated : text;
    }

    private static boolean containsCjk(String s) {
        for (int i = 0; i < s.length(); i++) {
            Character.UnicodeBlock block = Character.UnicodeBlock.of(s.charAt(i));
            if (block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                    || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                    || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS) {
                return true;
            }
        }
        return false;
    }

    private static String translateCode(int code, String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        switch (code) {
            case 421:
                return "服务器暂时无法提供服务或连接数已达上限，请稍后重试。";
            case 425:
                return "无法建立数据连接，请尝试切换被动或主动模式。";
            case 426:
                return "连接已关闭，传输已中止。";
            case 450:
                return "文件正忙或暂时无法操作，请稍后重试。";
            case 451:
                return "服务器处理出错，请稍后重试。";
            case 452:
                return "服务器存储空间不足。";
            case 500:
            case 501:
                return "服务器无法识别该命令或参数。";
            case 502:
            case 504:
                return "服务器不支持该操作。";
            case 503:
                return "命令顺序有误，请重新连接后重试。";
            case 530:
                if (lower.contains("too many") || lower.contains("lock") || lower.contains("block") || lower.contains("limit")) {
                    return "登录失败次数过多，请稍后再试。";
                }
                if (lower.contains("not logged") || lower.contains("please login")) {
                    return "请先登录。";
                }
                return "用户名或密码错误。";
            case 532:
                return "需要账户信息才能保存文件。";
            case 534:
                return "服务器安全策略拒绝了该请求，请检查加密设置。";
            case 550:
                if (lower.contains("permission") || lower.contains("denied") || lower.contains("access")) {
                    return "权限不足。";
                }
                if (lower.contains("not found") || lower.contains("no such")) {
                    return "找不到目标文件或目录。";
                }
                if (lower.contains("exist")) {
                    return "目标已存在。";
                }
                if (lower.contains("not a directory") || lower.contains("directory")) {
                    return "目标不是有效目录。";
                }
                return "操作被拒绝，请检查权限或路径。";
            case 552:
                return "文件大小超过限制或服务器空间不足。";
            case 553:
                return "文件名或路径不符合要求。";
            default:
                if (text.isEmpty()) {
                    return code > 0 ? "服务器返回异常，请稍后重试。" : "服务器没有响应。";
                }
                return null;
        }
    }

    void close() {
        try {
            ftp.disconnect();
        } catch (IOException ignored) {}
    }

    void logout() throws IOException {
        try {
            ftp.logout();
        } finally {
            close();
        }
    }

    String path() throws IOException {
        String path = ftp.printWorkingDirectory();
        require(path != null);
        return path;
    }

    FTPFile[] list() throws IOException {
        readAccess();
        return list(null);
    }

    FTPFile[] list(String directory) throws IOException {
        if (directory != null) {
            for (String part : parts(directory)) validate(part);
        }
        FTPFile[] files = ftp.mlistDir(directory);
        require(FTPReply.isPositiveCompletion(ftp.getReplyCode()));
        return Arrays.stream(files).filter(f -> !f.getName().equals(".") && !f.getName().equals(".."))
                .sorted(Comparator.comparing(FTPFile::isDirectory).reversed()
                        .thenComparing(FTPFile::getName, java.text.Collator.getInstance(Locale.CHINA)))
                .toArray(FTPFile[]::new);
    }

    static String version(FTPFile file) {
        String line = file.getRawListing();
        String prefix = "X.version=";
        if (line == null || !line.startsWith(prefix)) return null;
        int end = line.indexOf(';');
        return end == prefix.length() + 36 ? line.substring(prefix.length(), end) : null;
    }

    private static String encode(String path) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(path.getBytes(StandardCharsets.UTF_8));
    }

    void transfer(boolean move, String source, FTPFile file, String destination, FTPFile replace) throws IOException {
        if (!permits(move, file.isDirectory())) throw new IOException("权限不足。");
        String original = version(file), existing = replace == null ? "-" : version(replace);
        if (original == null || existing == null) throw new IOException("无法确认文件是否已更改，请刷新后重试。");
        String args = (move ? "MOVE " : "COPY ") + original + " " + existing + " "
                + encode(source) + " " + encode(destination);
        if (args.length() > 4089) throw new IOException("路径太长，请缩短文件夹名称。");
        int timeout = ftp.getSoTimeout();
        try {
            ftp.setSoTimeout(300_000);
            require(FTPReply.isPositiveCompletion(ftp.sendCommand("SITE", args)));
        } finally {
            if (ftp.isConnected()) ftp.setSoTimeout(timeout);
        }
    }

    // 先回退至公共父目录，再逐层进入。
    void go(String target) throws IOException {
        String[] from = parts(path()), to = parts(target);
        int common = 0;
        while (common < from.length && common < to.length && from[common].equals(to[common])) common++;
        for (int i = common; i < from.length; i++) require(ftp.changeToParentDirectory());
        for (int i = common; i < to.length; i++) {
            validate(to[i]);
            require(ftp.changeWorkingDirectory(to[i]));
        }
    }

    static String[] parts(String path) {
        return Arrays.stream(path.split("/")).filter(s -> !s.isEmpty()).toArray(String[]::new);
    }

    static void validate(String name) throws IOException {
        if (name.trim().isEmpty() || name.equals(".") || name.equals("..") || name.matches("(?s).*[/\\\\\r\n].*"))
            throw new IOException("请输入有效的文件或文件夹名称。");
    }

    void mkdir(String name) throws IOException {
        validate(name);
        require(ftp.makeDirectory(name));
    }

    void rename(String oldName, String name) throws IOException {
        validate(oldName);
        validate(name);
        require(ftp.rename(oldName, name));
    }

    void delete(FTPFile file) throws IOException {
        validate(file.getName());
        require(file.isDirectory() ? ftp.removeDirectory(file.getName()) : ftp.deleteFile(file.getName()));
    }

    private void progress(long size, IntConsumer update) {
        ftp.setCopyStreamListener(new CopyStreamAdapter() {
            private int last;
            @Override public void bytesTransferred(long total, int bytes, long streamSize) {
                int percent = size > 0 ? (int) Math.min(100, 100d * total / size) : 0;
                if (last != percent) update.accept(last = percent);
            }
        });
    }

    void upload(File file, String name, IntConsumer update) throws IOException {
        validate(name);
        progress(file.length(), update);
        try (InputStream in = new FileInputStream(file)) {
            require(ftp.storeFile(name, in));
        } finally {
            ftp.setCopyStreamListener(null);
        }
    }

    void download(FTPFile file, File target, IntConsumer update) throws IOException {
        validate(file.getName());
        Path dest = target.toPath().toAbsolutePath();
        Path tmp = Files.createTempFile(dest.getParent(), ".ftp-", ".part");
        try {
            progress(file.getSize(), update);
            try (OutputStream out = Files.newOutputStream(tmp)) {
                require(ftp.retrieveFile(file.getName(), out));
            }
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            ftp.setCopyStreamListener(null);
            Files.deleteIfExists(tmp);
        }
    }

    /** 将远端文件静默读取到内存（受大小上限约束），用于内置预览。 */
    byte[] readPreviewBytes(FTPFile file, long maxBytes, IntConsumer update) throws IOException {
        validate(file.getName());
        if (maxBytes > 0 && file.getSize() > maxBytes) {
            throw new IOException("文件超过预览上限（" + (maxBytes / (1024 * 1024)) + " MB），请使用“下载”保存到本地查看。");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(
                file.getSize() > 0 && file.getSize() < 1024 * 1024 ? (int) file.getSize() : 8192);
        try {
            progress(file.getSize(), update);
            try (InputStream in = ftp.retrieveFileStream(file.getName())) {
                if (in == null) {
                    require(false);
                }
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (maxBytes > 0 && total > maxBytes) {
                        throw new IOException("文件超过预览上限（" + (maxBytes / (1024 * 1024)) + " MB），请使用“下载”保存到本地查看。");
                    }
                    out.write(buf, 0, n);
                    if (file.getSize() > 0) {
                        update.accept((int) Math.min(100, 100d * total / file.getSize()));
                    }
                }
            }
            require(ftp.completePendingCommand());
            return out.toByteArray();
        } catch (IOException ex) {
            // 读取中途主动中止时确保连接状态干净
            try {
                ftp.abort();
            } catch (IOException ignored) {}
            throw ex;
        } finally {
            ftp.setCopyStreamListener(null);
        }
    }

    /** 将远端文件静默下载到受限临时目录并保留安全后缀。 */
    Path downloadToTemp(FTPFile file, Path tempDir, long maxBytes, IntConsumer update) throws IOException {
        validate(file.getName());
        if (maxBytes > 0 && file.getSize() > maxBytes) {
            throw new IOException("文件超过预览上限（" + (maxBytes / (1024 * 1024)) + " MB），请使用“下载”保存到本地查看。");
        }
        Files.createDirectories(tempDir);
        SecurityUtil.restrictToOwner(tempDir, true);
        String name = file.getName();
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String candidate = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (candidate.matches("[a-z0-9]{1,12}")) ext = "." + candidate;
        }
        Path tmp = Files.createTempFile(tempDir, "preview-", ext);
        SecurityUtil.restrictToOwner(tmp, false);
        try {
            progress(file.getSize(), update);
            try (OutputStream out = Files.newOutputStream(tmp)) {
                require(ftp.retrieveFile(file.getName(), out));
            }
            if (maxBytes > 0 && Files.size(tmp) > maxBytes) {
                throw new IOException("文件超过预览上限（" + (maxBytes / (1024 * 1024)) + " MB），请使用“下载”保存到本地查看。");
            }
            SecurityUtil.restrictToOwner(tmp, false);
            return tmp;
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(tmp);
            throw ex;
        } finally {
            ftp.setCopyStreamListener(null);
        }
    }

    /** 将修改后的字节写回指定远端目录（若期间已切换目录则保存后恢复）。 */
    void uploadBytesAt(String targetDir, String name, byte[] data) throws IOException {
        validate(name);
        String previous = path();
        boolean switched = targetDir != null && !targetDir.equals(previous);
        try {
            if (switched) go(targetDir);
            try (InputStream in = new ByteArrayInputStream(data)) {
                require(ftp.storeFile(name, in));
            }
        } finally {
            if (switched) {
                try { go(previous); } catch (IOException ignored) {}
            }
        }
    }
}
