package FTP.Server;

import FTP.Util.FileLogger;
import FTP.Util.SecurityUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.*;

/** 同一共享根目录内的复制和移动。路径均为虚拟绝对路径，不改变会话的工作目录。 */
final class FileOperations {
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMddHHmmss", Locale.ROOT)
            .withZone(ZoneOffset.UTC);
    private final FtpClientHandler handler;
    private final Path root;

    FileOperations(FtpClientHandler handler) {
        this.handler = handler;
        root = Paths.get(handler.rootDirectory());
    }

    static boolean temporary(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.startsWith(".ftp-upload-") && lower.endsWith(".tmp");
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
    }

    // LIST 只精确到分钟。用文件标识和高精度时间区分同名、同大小的替换文件。
    private static String version(Path path, BasicFileAttributes a) {
        String identity = path.getFileName() + "\n" + a.fileKey() + "\n" + a.creationTime() + "\n"
                + a.lastModifiedTime() + "\n" + a.size() + "\n" + a.isDirectory();
        return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
    }

    static String listing(Path path) throws IOException {
        BasicFileAttributes a = attributes(path);
        String type = a.isDirectory() || a.isSymbolicLink() && Files.isDirectory(path) ? "dir" : "file";
        String fact = a.isRegularFile() || a.isDirectory() ? "X.version=" + version(path, a) + ";" : "";
        return fact + "type=" + type + ";size=" + a.size()
                + ";modify=" + UTC.format(a.lastModifiedTime().toInstant()) + "; "
                + SecurityUtil.sanitizeSingleLine(path.getFileName().toString());
    }

    private Path resolve(String encoded) throws IOException {
        String path = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        if (!path.startsWith("/")) throw new IOException("路径无效。");
        Path result = root;
        for (String part : path.substring(1).split("/", -1)) {
            if (!ServerFunctions.isFilenameSafe(part) || temporary(part))
                throw new IOException("路径中有不支持的文件名。");
            result = result.resolve(part);
        }
        if (!result.startsWith(root) || SecurityUtil.containsSymlink(root, result)
                || !result.toFile().getCanonicalFile().toPath().startsWith(root))
            throw new IOException("路径超出共享目录或包含符号链接。");
        return result;
    }

    // SITE COPY|MOVE 源版本 目标版本（新建为 -） 源路径 目标路径
    void transfer(String[] args, boolean move, boolean admin) {
        try {
            Path source = resolve(args[3]);
            Path target = resolve(args[4]);
            BasicFileAttributes a = checkSource(source, args[1]);
            if (a.isDirectory() && !admin) throw new IOException("只有管理员能复制文件夹。");
            if (!Files.isDirectory(target.getParent(), NOFOLLOW_LINKS))
                throw new IOException("目标文件夹已被移动、重命名或删除。");
            Path parent = target.getParent().toRealPath();
            Path realSource = source.toRealPath();
            if (parent.startsWith(realSource) || (Files.exists(target, NOFOLLOW_LINKS) && Files.isSameFile(source, target)))
                throw new IOException("不能将文件或文件夹放入自身或其子文件夹。");
            if (move && parent.equals(realSource.getParent()))
                throw new IOException("文件已在此文件夹中。");
            if (!args[2].equals("-") && a.isDirectory()) throw new IOException("不能直接替换文件夹。");
            checkTarget(target, args[2]);
            if (move) {
                if (a.isDirectory() && Paths.get(handler.getCurrentDirectory()).startsWith(source))
                    throw new IOException("请先离开要移动的文件夹。");
                commit(source, source, target, args);
            } else {
                // 只在复制完整后发布，失败时只清理这次创建的临时目录。
                Path staging = Files.createDirectory(parent.resolve(".ftp-upload-" + UUID.randomUUID() + ".tmp"));
                boolean published = false;
                try {
                    Path copy = staging.resolve("data");
                    copyTree(source, copy);
                    commit(source, copy, target, args);
                    published = true;
                } finally {
                    try {
                        if (published) Files.delete(staging);
                        else removeTree(staging);
                    } catch (IOException ex) {
                        FileLogger.error("清理复制临时目录失败：" + staging);
                    }
                }
            }
            FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), move ? "MOVE" : "COPY",
                    root.relativize(source) + " -> " + root.relativize(target));
            handler.sendReply(250, move ? "移动完成。" : "复制完成。");
        } catch (IllegalArgumentException ex) {
            handler.sendReply(553, "路径格式无效。");
        } catch (FileAlreadyExistsException ex) {
            handler.sendReply(550, "目标已有同名项，请刷新后重试。");
        } catch (NoSuchFileException ex) {
            handler.sendReply(550, "文件或文件夹已被删除、移动或重命名，请刷新后重试。");
        } catch (FileSystemException | SecurityException ex) {
            handler.sendReply(450, "无法完成操作，请检查文件占用、访问权限和剩余空间。");
        } catch (IOException ex) {
            handler.sendReply(550, ex.getMessage());
        }
    }

    private static BasicFileAttributes checkSource(Path source, String expected) throws IOException {
        BasicFileAttributes a = attributes(source);
        if ((!a.isDirectory() && !a.isRegularFile()) || !version(source, a).equals(expected))
            throw new IOException("“" + source.getFileName() + "”已更改或被替换，请重新选择。");
        return a;
    }

    private static void checkTarget(Path target, String expected) throws IOException {
        if (expected.equals("-")) {
            if (Files.exists(target, NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(target.toString());
        } else {
            BasicFileAttributes a = attributes(target);
            if (!a.isRegularFile() || !version(target, a).equals(expected))
                throw new IOException("同名文件已改变，未替换。请刷新后重试。");
        }
    }

    private void commit(Path source, Path prepared, Path target, String[] args) throws IOException {
        synchronized (handler.getConfig().fileChanges) {
            if (handler.isClosed()) throw new IOException("连接已断开。");
            resolve(args[3]);
            resolve(args[4]);
            checkSource(source, args[1]);
            checkTarget(target, args[2]);
            if (args[2].equals("-")) Files.move(prepared, target);
            else Files.move(prepared, target, ATOMIC_MOVE, REPLACE_EXISTING);
        }
    }

    private void copyTree(Path source, Path target) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
                if (temporary(dir.getFileName().toString()) || !dir.toRealPath().startsWith(root))
                    throw new IOException("文件夹正在写入或包含不可访问的目录。");
                Files.createDirectory(target.resolve(source.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
                if (handler.isClosed()) throw new IOException("连接已断开。");
                if (!a.isRegularFile() || temporary(file.getFileName().toString()))
                    throw new IOException("无法复制符号链接、特殊文件或正在上传的文件。");
                long limit = handler.getConfig().getMaxUploadBytes();
                if (limit > 0 && a.size() > limit) throw new IOException("“" + file.getFileName() + "”超过单文件大小上限。");
                Path dest = target.resolve(source.relativize(file));
                try (InputStream in = Files.newInputStream(file, NOFOLLOW_LINKS)) {
                    Files.copy(in, dest);
                }
                checkSource(file, version(file, a));
                Files.setLastModifiedTime(dest, a.lastModifiedTime());
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void removeTree(Path staging) throws IOException {
        Files.walkFileTree(staging, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult postVisitDirectory(Path dir, IOException ex) throws IOException {
                if (ex != null) throw ex;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
