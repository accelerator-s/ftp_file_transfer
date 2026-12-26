package FTP.Server;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import FTP.Util.FileLogger;
import FTP.Util.SecurityUtil;
import FTP.Util.Util;

/**
 * FTP 服务端的命令实现。
 */
public class ServerFunctions {
	private static final Set<String> RESERVED_NAMES = new HashSet<>(Arrays.asList(
			"CON", "PRN", "AUX", "NUL",
			"COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
			"LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
	));

	private final FtpClientHandler handler;
	private File pendingRenameFile;

	public ServerFunctions(FtpClientHandler handler) {
		this.handler = handler;
	}

	void clearPendingRename() {
		pendingRenameFile = null;
	}

	private boolean isPathSafe(File file) {
		try {
			File rootDir = new File(handler.rootDirectory()).getCanonicalFile();
			if (handler.getConfig().isSymlinkDeny()
					&& SecurityUtil.containsSymlink(rootDir.toPath(), file.toPath())) {
				return false;
			}
			File targetFile = file.getCanonicalFile();
			return targetFile.toPath().startsWith(rootDir.toPath());
		} catch (IOException e) {
			Util.printRedColor("校验路径失败：" + Util.describe(e));
			return false;
		}
	}

	private boolean isRootDirectory(File file) {
		try {
			File rootDir = new File(handler.rootDirectory()).getCanonicalFile();
			return file.getCanonicalFile().equals(rootDir);
		} catch (IOException e) {
			return false;
		}
	}

	private File resolveAndValidatePath(String baseDir, String pathArg) {
		if (pathArg == null || pathArg.trim().isEmpty()) return null;
		try {
			File rootDir = new File(handler.rootDirectory()).getCanonicalFile();
			String trimmed = pathArg.trim();
			if (!isSafePathArg(trimmed)) return null;
			File rawTarget;
			if (trimmed.startsWith("/")) {
				String rel = trimmed.replaceAll("^/+", "");
				rawTarget = rel.isEmpty() ? rootDir : new File(rootDir, rel);
			} else {
				rawTarget = new File(new File(baseDir), trimmed);
			}
			if (handler.getConfig().isSymlinkDeny()
					&& SecurityUtil.containsSymlink(rootDir.toPath(), rawTarget.toPath())) {
				return null;
			}
			File resolved = rawTarget.getCanonicalFile();
			return isPathSafe(resolved) ? resolved : null;
		} catch (IOException e) {
			return null;
		}
	}

	public File resolvePathToFile(String pathArg) {
		if (pathArg == null || pathArg.trim().isEmpty()) return null;
		return resolveAndValidatePath(handler.getCurrentDirectory(), pathArg);
	}

	/**
	 * 解析文件/目录操作的目标路径（支持相对文件名、相对子路径及以 '/' 开头的虚拟绝对路径）。
	 * 返回 null 表示路径或文件名不合法，应返回 553。
	 */
	private File resolveTargetFile(String rawArg) {
		if (rawArg == null) return null;
		String path = rawArg.trim();
		if (path.isEmpty() || "/".equals(path)) return null;
		// 去除尾部斜杠（例如 RMD /dir/ 或 MKD dir/）
		while (path.length() > 1 && path.endsWith("/")) {
			path = path.substring(0, path.length() - 1);
		}
		if (!isSafePathArg(path)) return null;
		int lastSlash = path.lastIndexOf('/');
		File parent;
		String name;
		if (lastSlash < 0) {
			parent = new File(handler.getCurrentDirectory());
			name = path;
		} else {
			String parentPath = lastSlash == 0 ? "/" : path.substring(0, lastSlash);
			parent = resolvePathToFile(parentPath);
			name = path.substring(lastSlash + 1);
		}
		if (parent == null || !isFilenameSafe(name)) return null;
		return new File(parent, name);
	}

	private boolean isSafePathArg(String arg) {
		if (arg == null || arg.trim().isEmpty()) return false;
		if (arg.contains("\\")) return false;
		for (int i = 0; i < arg.length(); i++) {
			char c = arg.charAt(i);
			if (c < 0x20 || c == 0x7f || c == ':') return false;
		}
		String[] segments = arg.split("/");
		for (String seg : segments) {
			if ("..".equals(seg) || FileOperations.temporary(seg)) return false;
		}
		return true;
	}

	static boolean isFilenameSafe(String filename) {
		if (filename == null || filename.isEmpty()) return false;
		if (filename.equals(".") || filename.equals("..")) return false;
		if (filename.getBytes(StandardCharsets.UTF_8).length > 255) return false;
		if (filename.endsWith(" ") || filename.endsWith(".")) return false;
		for (int i = 0; i < filename.length(); i++) {
			char c = filename.charAt(i);
			if (c < 0x20 || c == 0x7f) return false;
		}
		if (filename.contains("..") || filename.contains("/") || filename.contains("\\")
				|| filename.contains(":") || filename.contains("|")
				|| filename.contains(">") || filename.contains("<")
				|| filename.contains("*") || filename.contains("?")) {
			return false;
		}
		String base = filename;
		int dot = base.indexOf('.');
		if (dot >= 0) base = base.substring(0, dot);
		return !RESERVED_NAMES.contains(base.toUpperCase(Locale.ROOT));
	}

	private void throttleSpeed(long totalBytes, long startNanos, int limitKbps) {
		if (limitKbps <= 0 || totalBytes <= 0) return;
		long expectedNanos = (totalBytes * 1_000_000_000L) / (limitKbps * 1024L);
		long elapsedNanos = System.nanoTime() - startNanos;
		long sleepNanos = expectedNanos - elapsedNanos;
		if (sleepNanos > 1_000_000L) {
			try {
				Thread.sleep(sleepNanos / 1_000_000L, (int) (sleepNanos % 1_000_000L));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static String stripListFlags(String rawArg) {
		if (rawArg == null) return "";
		String s = rawArg.trim();
		while (s.startsWith("-")) {
			int sp = s.indexOf(' ');
			String token = sp < 0 ? s : s.substring(0, sp);
			if ("--".equals(token)) {
				s = sp < 0 ? "" : s.substring(sp + 1).trim();
				break;
			}
			if (!token.matches("-[a-zA-Z0-9]+")) {
				break;
			}
			s = sp < 0 ? "" : s.substring(sp + 1).trim();
		}
		return s;
	}

	private File resolveListTarget(String rawArg) {
		String pathArg = stripListFlags(rawArg);
		if (pathArg.isEmpty()) {
			return new File(handler.getCurrentDirectory());
		}
		return resolvePathToFile(pathArg);
	}

	private static String formatUnixListLine(File file, SimpleDateFormat recentFormat, SimpleDateFormat oldFormat,
											   long currentTime, long sixMonthsInMillis) {
		String permissions = file.isDirectory() ? "drwxr-xr-x" : "-rw-r--r--";
		long size = file.length();
		long lastModified = file.lastModified();
		String date = (currentTime - lastModified < sixMonthsInMillis && lastModified <= currentTime)
				? recentFormat.format(new Date(lastModified))
				: oldFormat.format(new Date(lastModified));
		String safeName = SecurityUtil.sanitizeSingleLine(file.getName());
		return String.format(Locale.ENGLISH, "%s 1 ftp ftp %d %s %s", permissions, size, date, safeName);
	}

	protected void handleListCommand(String arg, boolean machine) {
		if (handler.isDataProtectionRequired() && !handler.isDataProtectionActive()) {
			handler.sendReply(534, "请先发送 PBSZ 0 和 PROT P 启用数据连接加密。");
			return;
		}
		File target = resolveListTarget(arg);
		if (target == null || !isPathSafe(target)) {
			handler.sendReply(550, "无权访问该目录。");
			return;
		}
		if (!target.exists()) {
			handler.sendReply(550, "目录不存在。");
			return;
		}
		if (machine && !target.isDirectory()) {
			handler.sendReply(550, "目标已不是文件夹。");
			return;
		}
		File[] entries;
		if (target.isDirectory()) {
			entries = target.listFiles();
			if (entries == null) {
				handler.sendReply(550, "目录不存在。");
				return;
			}
		} else {
			entries = new File[]{ target };
		}

		Socket dataSocket = null;
		PrintWriter dataOut = null;
		boolean transferOk = false;
		handler.sendReply(150, "正在发送目录列表。");

		try {
			dataSocket = handler.getDataSocket();
			dataOut = new PrintWriter(new OutputStreamWriter(dataSocket.getOutputStream(), StandardCharsets.UTF_8), true);

			SimpleDateFormat recentFormat = new SimpleDateFormat("MMM dd HH:mm", Locale.ENGLISH);
			SimpleDateFormat oldFormat = new SimpleDateFormat("MMM dd  yyyy", Locale.ENGLISH);
			long currentTime = System.currentTimeMillis();
			long sixMonthsInMillis = 6L * 30L * 24L * 60L * 60L * 1000L;
			boolean denySymlinks = handler.getConfig().isSymlinkDeny();

			for (File file : entries) {
				if (denySymlinks && Files.isSymbolicLink(file.toPath())) continue;
				String name = file.getName();
				// 隐藏未完成上传的临时文件
				if (FileOperations.temporary(name)) continue;
				if (machine) {
					try {
						dataOut.print(FileOperations.listing(file.toPath()) + "\r\n");
					} catch (java.nio.file.NoSuchFileException ignored) {
						// 枚举过程中已被移走。
					}
				} else {
					dataOut.print(formatUnixListLine(file, recentFormat, oldFormat, currentTime, sixMonthsInMillis) + "\r\n");
				}
			}
			dataOut.flush();
			if (dataOut.checkError()) throw new IOException("目录列表发送失败。");
			transferOk = true;
		} catch (IOException e) {
			handler.sendReply(426, "连接已关闭，传输中止。");
		} finally {
			if (dataOut != null) dataOut.close();
			if (dataSocket != null) {
				try {
					dataSocket.close();
				} catch (IOException e) {
					Util.printRedColor("关闭数据套接字失败：" + Util.describe(e));
				}
			}
			if (transferOk) {
				handler.sendReply(226, "目录列表发送完毕。");
			}
		}
	}

	protected void handleNlstCommand(String arg) {
		if (handler.isDataProtectionRequired() && !handler.isDataProtectionActive()) {
			handler.sendReply(534, "请先发送 PBSZ 0 和 PROT P 启用数据连接加密。");
			return;
		}
		File target = resolveListTarget(arg);
		if (target == null || !isPathSafe(target)) {
			handler.sendReply(550, "无权访问该目录。");
			return;
		}
		if (!target.exists()) {
			handler.sendReply(550, "目录不存在。");
			return;
		}
		File[] entries = target.isDirectory() ? target.listFiles() : new File[]{ target };
		if (entries == null) {
			handler.sendReply(550, "目录不存在。");
			return;
		}

		Socket dataSocket = null;
		PrintWriter dataOut = null;
		boolean transferOk = false;
		handler.sendReply(150, "正在发送文件名列表。");

		try {
			dataSocket = handler.getDataSocket();
			dataOut = new PrintWriter(new OutputStreamWriter(dataSocket.getOutputStream(), StandardCharsets.UTF_8), true);
			boolean denySymlinks = handler.getConfig().isSymlinkDeny();
			for (File file : entries) {
				if (denySymlinks && Files.isSymbolicLink(file.toPath())) continue;
				String name = file.getName();
				if (FileOperations.temporary(name)) continue;
				dataOut.print(SecurityUtil.sanitizeSingleLine(name) + "\r\n");
			}
			dataOut.flush();
			if (dataOut.checkError()) throw new IOException("目录列表发送失败。");
			transferOk = true;
		} catch (IOException e) {
			handler.sendReply(426, "连接已关闭，传输中止。");
		} finally {
			if (dataOut != null) dataOut.close();
			if (dataSocket != null) {
				try {
					dataSocket.close();
				} catch (IOException e) {
					Util.printRedColor("关闭数据套接字失败：" + Util.describe(e));
				}
			}
			if (transferOk) {
				handler.sendReply(226, "文件名列表发送完毕。");
			}
		}
	}

	protected void handleUploadFileCommand(String filename) {
		if (handler.isDataProtectionRequired() && !handler.isDataProtectionActive()) {
			handler.sendReply(534, "请先发送 PBSZ 0 和 PROT P 启用数据连接加密。");
			return;
		}
		if (filename == null || filename.trim().isEmpty()) {
			handler.sendReply(501, "命令参数格式有误。");
			return;
		}
		File file = resolveTargetFile(filename);
		if (file == null) {
			handler.sendReply(553, "文件名不符合要求。");
			Util.printRedColor("已拒绝不安全的文件名：" + SecurityUtil.sanitizeSingleLine(filename));
			return;
		}
		File dir = file.getParentFile();
		if (dir == null || !isPathSafe(file) || !isPathSafe(dir)) {
			FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "PATH_DENIED", "STOR " + filename);
			handler.sendReply(550, "路径超出根目录，无法访问。");
			return;
		}
		if (!dir.exists() || !dir.isDirectory()) {
			handler.sendReply(550, "目标目录不存在。");
			return;
		}
		if (file.isDirectory()) {
			handler.sendReply(550, "目标已是目录。");
			return;
		}

		FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "STOR", filename);
		handler.sendReply(150, "正在建立数据连接。");

		Socket dataSocket = null;
		FileOutputStream fos = null;
		Path tmpFile = null;
		boolean committed = false;
		long maxBytes = handler.getConfig().getMaxUploadBytes();
		int limitKbps = handler.getConfig().getMaxTransferKbps();

		try {
			dataSocket = handler.getDataSocket();
			InputStream dataIn = dataSocket.getInputStream();
			tmpFile = Files.createTempFile(dir.toPath(), ".ftp-upload-", ".tmp");
			fos = new FileOutputStream(tmpFile.toFile());

			byte[] buffer = new byte[8192];
			int bytesRead;
			long total = 0;
			long startNanos = System.nanoTime();
			while ((bytesRead = dataIn.read(buffer)) != -1) {
				total += bytesRead;
				if (maxBytes > 0 && total > maxBytes) {
					FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "QUOTA_EXCEEDED", "STOR " + filename);
					handler.sendReply(552, "文件大小超过允许上限。");
					return;
				}
				fos.write(buffer, 0, bytesRead);
				throttleSpeed(total, startNanos, limitKbps);
			}
			fos.flush();
			fos.close();
			fos = null;

			synchronized (handler.getConfig().fileChanges) {
				if (handler.isClosed()) throw new IOException("连接已断开。");
				if (!isPathSafe(file)) throw new IOException("路径校验失败。");
				try {
					Files.move(tmpFile, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				} catch (IOException ex) {
					Files.move(tmpFile, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
				}
			}
			committed = true;
			handler.sendReply(226, "传输完成。");
		} catch (IOException e) {
			handler.sendReply(426, "连接已关闭，传输中止。");
			Util.printRedColor("\n上传失败：" + Util.describe(e));
		} finally {
			try {
				if (fos != null) fos.close();
				if (dataSocket != null) dataSocket.close();
				if (!committed && tmpFile != null) Files.deleteIfExists(tmpFile);
			} catch (IOException e) {
				Util.printRedColor("\n关闭数据流或套接字失败：" + Util.describe(e));
			}
		}
	}

	protected void handleDownloadFileCommand(String filename) {
		if (handler.isDataProtectionRequired() && !handler.isDataProtectionActive()) {
			handler.sendReply(534, "请先发送 PBSZ 0 和 PROT P 启用数据连接加密。");
			return;
		}
		if (filename == null || filename.trim().isEmpty()) {
			handler.sendReply(501, "命令参数格式有误。");
			return;
		}
		File file = resolveTargetFile(filename);
		if (file == null) {
			handler.sendReply(553, "文件名不符合要求。");
			return;
		}
		if (!isPathSafe(file)) {
			FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "PATH_DENIED", "RETR " + filename);
			handler.sendReply(550, "路径超出根目录，无法访问。");
			return;
		}
		if (!file.exists() || !file.isFile()) {
			handler.sendReply(550, "文件不存在。");
			return;
		}

		handler.sendReply(150, "正在建立数据连接。");
		Socket dataSocket = null;
		FileInputStream fis = null;
		int limitKbps = handler.getConfig().getMaxTransferKbps();

		try {
			dataSocket = handler.getDataSocket();
			fis = new FileInputStream(file);
			OutputStream dataOut = dataSocket.getOutputStream();

			byte[] buffer = new byte[8192];
			int bytesRead;
			long total = 0;
			long startNanos = System.nanoTime();
			while ((bytesRead = fis.read(buffer)) != -1) {
				dataOut.write(buffer, 0, bytesRead);
				total += bytesRead;
				throttleSpeed(total, startNanos, limitKbps);
			}
			dataOut.flush();
			handler.sendReply(226, "传输完成。");
		} catch (IOException e) {
			handler.sendReply(426, "连接已关闭，传输中止。");
			Util.printRedColor("下载失败：" + Util.describe(e));
		} finally {
			try {
				if (fis != null) fis.close();
				if (dataSocket != null) dataSocket.close();
			} catch (IOException e) {
				Util.printRedColor("关闭数据流或套接字失败：" + Util.describe(e));
			}
		}
	}

	protected void handleDeleteFileCommand(String filename) {
		if (filename == null || filename.trim().isEmpty()) {
			handler.sendReply(501, "命令参数格式有误。");
			return;
		}
		File file = resolveTargetFile(filename);
		if (file == null) {
			handler.sendReply(553, "文件名不符合要求。");
			return;
		}
		if (!isPathSafe(file)) {
			FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "PATH_DENIED", "DELE " + filename);
			handler.sendReply(550, "路径超出根目录，无法访问。");
			return;
		}
		if (!file.exists() || !file.isFile()) {
			handler.sendReply(550, "文件不存在。");
			return;
		}

		FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "DELE", filename);
		boolean changed;
		synchronized (handler.getConfig().fileChanges) {
			changed = file.delete();
		}
		if (changed) {
			handler.sendReply(250, "文件已删除。");
		} else {
			handler.sendReply(450, "文件删除失败。");
		}
	}

	protected void handleCreateDirectory(String dirName) {
		if (dirName == null || dirName.trim().isEmpty()) {
			handler.sendReply(501, "命令参数格式有误。");
			return;
		}
		File newDir = resolveTargetFile(dirName);
		if (newDir == null) {
			handler.sendReply(553, "目录名不符合要求。");
			return;
		}
		if (!isPathSafe(newDir)) {
			FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "PATH_DENIED", "MKD " + dirName);
			handler.sendReply(550, "路径超出根目录，无法访问。");
			return;
		}
		if (newDir.exists()) {
			handler.sendReply(550, "目录已存在。");
			return;
		}

		FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "MKD", dirName);
		boolean changed;
		synchronized (handler.getConfig().fileChanges) {
			changed = newDir.mkdir();
		}
		if (changed) {
			String vpath = toVirtualPath(newDir);
			handler.sendReply(257, "\"" + vpath.replace("\"", "\"\"") + "\" 目录已创建。");
		} else {
			handler.sendReply(550, "无法创建目录。");
		}
	}

	protected void handleDeleteDirectoryCommand(String dirName) {
		if (dirName == null || dirName.trim().isEmpty()) {
			handler.sendReply(501, "命令参数格式有误。");
			return;
		}
		File dir = resolveTargetFile(dirName);
		if (dir == null) {
			handler.sendReply(553, "目录名不符合要求。");
			return;
		}
		if (!isPathSafe(dir) || isRootDirectory(dir)) {
			FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "PATH_DENIED", "RMD " + dirName);
			handler.sendReply(550, "路径超出允许范围，无法删除。");
			return;
		}
		if (!dir.exists() || !dir.isDirectory()) {
			handler.sendReply(550, "目录不存在。");
			return;
		}

		FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "RMD", dirName);
		boolean changed;
		synchronized (handler.getConfig().fileChanges) {
			changed = dir.delete();
		}
		if (changed) {
			handler.sendReply(250, "目录已删除。");
		} else if (isDirectoryNonEmpty(dir)) {
			handler.sendReply(550, "目录非空，无法删除。");
		} else {
			handler.sendReply(450, "无法删除目录。");
		}
	}

	private static boolean isDirectoryNonEmpty(File dir) {
		try (java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(dir.toPath())) {
			return stream.iterator().hasNext();
		} catch (IOException ignored) {
			return false;
		}
	}

	protected void handleRenameFromCommand(String oldName) {
		if (oldName == null || oldName.trim().isEmpty()) {
			handler.sendReply(501, "命令参数格式有误。");
			return;
		}
		File file = resolveTargetFile(oldName);
		if (file == null) {
			handler.sendReply(553, "文件名不符合要求。");
			return;
		}
		if (!isPathSafe(file) || isRootDirectory(file)) {
			FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "PATH_DENIED", "RNFR " + oldName);
			handler.sendReply(550, "路径超出允许范围，无法访问。");
			return;
		}
		if (!file.exists()) {
			handler.sendReply(550, "文件或目录不存在。");
			return;
		}

		FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "RNFR", oldName);
		pendingRenameFile = file;
		handler.sendReply(350, "文件或目录存在，请发送新名称。");
	}

	protected void handleRenameToCommand(String newName) {
		if (newName == null || newName.trim().isEmpty()) {
			handler.sendReply(501, "命令参数格式有误。");
			return;
		}
		File destFile = resolveTargetFile(newName);
		if (destFile == null) {
			handler.sendReply(553, "文件名不符合要求。");
			pendingRenameFile = null;
			return;
		}
		if (pendingRenameFile == null) {
			handler.sendReply(503, "命令顺序有误。");
			return;
		}
		File sourceFile = pendingRenameFile;
		pendingRenameFile = null;

		if (!isPathSafe(sourceFile) || isRootDirectory(sourceFile) || !isPathSafe(destFile) || isRootDirectory(destFile)) {
			FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "PATH_DENIED", "RNTO " + newName);
			handler.sendReply(550, "路径超出允许范围，无法访问。");
			return;
		}
		if (!sourceFile.exists()) {
			handler.sendReply(550, "源文件或目录已不存在。");
			return;
		}
		if (destFile.exists()) {
			handler.sendReply(550, "目标名称已存在。");
			return;
		}

		FileLogger.logAudit(handler.getCurrentUsername(), handler.getClientAddress(), "RNTO", newName);
		boolean changed;
		synchronized (handler.getConfig().fileChanges) {
			changed = !destFile.exists() && sourceFile.renameTo(destFile);
		}
		if (changed) {
			handler.sendReply(250, "重命名成功。");
		} else {
			handler.sendReply(550, "重命名失败。");
		}
	}

	protected void handleChangeWorkingDirectory(String dir) {
		if (dir == null || dir.trim().isEmpty()) {
			handler.sendReply(501, "命令参数格式有误。");
			return;
		}
		File newDir = resolvePathToFile(dir);
		if (newDir == null) {
			handler.sendReply(550, "路径超出允许范围，无法访问。");
			return;
		}
		if (!newDir.exists() || !newDir.isDirectory()) {
			handler.sendReply(550, "目录不存在或目标不是目录。");
			return;
		}
		handler.setCurrentDirectory(newDir.getAbsolutePath());
		handler.sendReply(250, "已切换到目录：" + toVirtualPath(newDir));
	}

	protected void handleChangeToParentDirectory() {
		String currentDir = handler.getCurrentDirectory();
		File current = new File(currentDir);
		if (isRootDirectory(current)) {
			handler.sendReply(200, "已在根目录。");
			return;
		}
		File parent = current.getParentFile();
		if (parent == null || !isPathSafe(parent)) {
			handler.sendReply(550, "无法返回上级目录。");
			return;
		}
		handler.setCurrentDirectory(parent.getAbsolutePath());
		handler.sendReply(200, "已返回上级目录。");
	}

	private String toVirtualPath(File target) {
		try {
			File root = new File(handler.rootDirectory()).getCanonicalFile();
			File canon = target.getCanonicalFile();
			String rel = root.toPath().relativize(canon.toPath()).toString().replace(File.separatorChar, '/');
			return "/" + rel;
		} catch (IOException e) {
			return "/";
		}
	}

	protected void handlePrintWorkingDirectory() {
		try {
			String relativePath = toVirtualPath(new File(handler.getCurrentDirectory()));
			handler.sendReply(257, "\"" + relativePath + "\" 是当前工作目录。");
		} catch (Exception e) {
			handler.sendReply(550, "无法获取当前工作目录。");
			Util.printRedColor("执行 PWD 失败：" + Util.describe(e));
		}
	}
}
