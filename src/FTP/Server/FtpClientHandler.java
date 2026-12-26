package FTP.Server;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

import org.mindrot.jbcrypt.BCrypt;

import FTP.Util.FileLogger;
import FTP.Util.SecurityUtil;
import FTP.Util.Util;

/**
 * 处理 FTP 客户端连接。
 * 每个实例负责一个连接的完整会话。
 */
public class FtpClientHandler implements Runnable {
	private static final int MAX_COMMAND_LENGTH = 4096;
	private static final int MAX_INVALID_COMMANDS = 20;
	private static final int MAX_PASSWORD_LENGTH = 128;
	private static final int TLS_HANDSHAKE_TIMEOUT_MS = 15_000;
	private static final int DATA_CONNECT_TIMEOUT_MS = 10_000;
	private static final int DATA_IO_TIMEOUT_MS = 30_000;
	// 用于不存在/已停用用户的恒定时间 BCrypt 校验，减少账号枚举时间差
	private static final String DUMMY_BCRYPT_HASH = BCrypt.hashpw("dummy-timing-shield-value", BCrypt.gensalt(12));
	private static final SecureRandom SECURE_RANDOM = new SecureRandom();

	private volatile Socket controlSocket;
	private String connectionMode;
	private volatile ServerSocket passiveDataSocket;
	private String passiveDataIp;
	private Integer passiveDataPort;
	private volatile Socket dataConnection;
	private String activeDataIp;
	private Integer activeDataPort;
	private BufferedReader in;
	private PrintWriter out;
	private String usernameBuffer = null;
	private volatile User currentUser;
	private String command;
	private final ServerFunctions serverFunctions;
	private String currentDirectory;
	private final String root;
	private String transferType = "A";
	private final ServerConfig config;
	private final LoginThrottle loginThrottle;
	private final UserStore userStore;
	private final long connectedAt = System.currentTimeMillis();
	private volatile long lastActivityAt;
	private volatile boolean closed;
	private volatile boolean tlsActive;
	private volatile String disconnectReason;
	private boolean dataProtection;
	private int invalidCommands;

	public FtpClientHandler(Socket controlSocket, ServerConfig config, LoginThrottle loginThrottle, UserStore userStore) throws IOException {
		this.controlSocket = controlSocket;
		this.config = config != null ? config : new ServerConfig();
		this.loginThrottle = loginThrottle;
		this.userStore = userStore != null ? userStore : new FileUserStore(FtpServer.USERS_FILE);
		currentUser = new User();
		serverFunctions = new ServerFunctions(this);
		root = new File(this.config.getRootDirectory()).getCanonicalPath();
		currentDirectory = root;
		this.lastActivityAt = System.currentTimeMillis();
		this.tlsActive = false;
		this.dataProtection = false;
		this.invalidCommands = 0;
	}

	@Override
	public void run() {
		String clientIp = getClientAddress();
		System.out.println("\n[连接] 客户端地址：" + clientIp);

		try {
			applyControlTimeout(false);
			in = new BufferedReader(new InputStreamReader(controlSocket.getInputStream(), StandardCharsets.UTF_8));
			out = new PrintWriter(new OutputStreamWriter(controlSocket.getOutputStream(), StandardCharsets.UTF_8), true);

			sendReply(220, "欢迎连接 FTP 服务器。");

			while (!closed) {
				command = readLineLimited(in, MAX_COMMAND_LENGTH);
				if (closed || command == null) {
					if (!closed && command == null) setDisconnectReason("对端关闭连接");
					break;
				}
				lastActivityAt = System.currentTimeMillis();
				if (command.trim().isEmpty()) {
					if (++invalidCommands >= MAX_INVALID_COMMANDS) {
						setDisconnectReason("无效命令过多");
						sendReply(421, "无效命令过多，连接已关闭。");
						return;
					}
					sendReply(500, "空命令。");
					continue;
				}
				String[] commandParts = command.split(" ", 2);
				String commandName = commandParts[0].toUpperCase(Locale.ROOT);
				String commandArg = (commandParts.length > 1) ? commandParts[1] : null;

				if (config.isTlsRequired() && !tlsActive
						&& !commandName.equals("AUTH")
						&& !commandName.equals("QUIT")
						&& !commandName.equals("FEAT")) {
					sendReply(534, "请先发送 AUTH TLS 命令。");
					if (++invalidCommands >= MAX_INVALID_COMMANDS) {
						setDisconnectReason("未启用 TLS 且无效命令过多");
						sendReply(421, "无效命令过多，连接已关闭。");
						return;
					}
					continue;
				}

				if (!commandName.equals("PASS")) {
					FileLogger.logCommand(getCurrentUsername(), commandName);
				}
				String mode = connectionMode == null ? "未设置" : ("PASSIVE".equals(connectionMode) ? "被动" : "主动");
				String role = currentUser.getProfile() == null ? "未登录" : currentUser.getProfile().toString();
				System.out.printf("[命令] %-5s  角色：%s  传输模式：%s%n", commandName, role, mode);

				switch (commandName) {
					case "AUTH":
						invalidCommands = 0;
						if (!handleAuthCommand(commandArg)) {
							setDisconnectReason("TLS 握手失败");
							return;
						}
						break;

					case "PBSZ":
						invalidCommands = 0;
						handlePbszCommand(commandArg);
						break;

					case "PROT":
						invalidCommands = 0;
						handleProtCommand(commandArg);
						break;

					case "SYST":
						invalidCommands = 0;
						sendReply(215, "UNIX Type: L8");
						break;

					case "FEAT":
						invalidCommands = 0;
						sendReplyMultilineStart(211, "支持以下扩展：");
						sendReplyMultilineBody(" UTF8");
						sendReplyMultilineBody(" SIZE");
						sendReplyMultilineBody(" MDTM");
						sendReplyMultilineBody(" TVFS");
						sendReplyMultilineBody(" EPSV");
						if (config.getSslContext() != null) {
							sendReplyMultilineBody(" AUTH TLS");
							sendReplyMultilineBody(" PBSZ");
							sendReplyMultilineBody(" PROT");
						}
						sendReply(211, "以上为全部扩展。");
						break;

					case "OPTS":
						invalidCommands = 0;
						if (commandArg != null && commandArg.trim().toUpperCase(Locale.ROOT).startsWith("UTF8 ON")) {
							sendReply(200, "已启用 UTF-8。");
						} else if (commandArg != null && commandArg.trim().toUpperCase(Locale.ROOT).startsWith("UTF8 OFF")) {
							sendReply(504, "UTF-8 始终开启。");
						} else {
							sendReply(501, "命令参数格式有误。");
						}
						break;

					case "SITE":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR)) {
							handleSiteCommand(commandArg);
						}
						break;

					case "NOOP":
						invalidCommands = 0;
						sendReply(200, "命令执行成功。");
						break;

					case "TYPE":
						invalidCommands = 0;
						handleTypeCommand(commandArg);
						break;

					case "USER":
						invalidCommands = 0;
						handleUserCommand(commandArg);
						break;

					case "PASS":
						invalidCommands = 0;
						handlePassCommand(commandArg);
						break;

					case "PASV":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							handlePasvCommand();
						break;

					case "EPSV":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							handleEpsvCommand(commandArg);
						break;

					case "PORT":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							handlePortCommand(commandArg);
						break;

					case "MLSD":
					case "LIST":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							serverFunctions.handleListCommand(commandArg, commandName.equals("MLSD"));
						closeDataSocket();
						break;

					case "NLST":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							serverFunctions.handleNlstCommand(commandArg);
						closeDataSocket();
						break;

					case "STOR":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							serverFunctions.handleUploadFileCommand(commandArg);
						closeDataSocket();
						break;

					case "RETR":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							serverFunctions.handleDownloadFileCommand(commandArg);
						closeDataSocket();
						break;

					case "SIZE":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							handleSizeCommand(commandArg);
						break;

					case "MDTM":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							handleMdtmCommand(commandArg);
						break;

					case "DELE":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							serverFunctions.handleDeleteFileCommand(commandArg);
						break;

					case "MKD":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.ADMINISTRADOR))
							serverFunctions.handleCreateDirectory(commandArg);
						break;

					case "RMD":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.ADMINISTRADOR))
							serverFunctions.handleDeleteDirectoryCommand(commandArg);
						break;

					case "RNFR":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.ADMINISTRADOR))
							serverFunctions.handleRenameFromCommand(commandArg);
						break;

					case "RNTO":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.ADMINISTRADOR))
							serverFunctions.handleRenameToCommand(commandArg);
						break;

					case "CWD":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							serverFunctions.handleChangeWorkingDirectory(commandArg);
						break;

					case "CDUP":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							serverFunctions.handleChangeToParentDirectory();
						break;

					case "PWD":
						invalidCommands = 0;
						if (checkAuthentication(UserProfile.BASICO, UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR))
							serverFunctions.handlePrintWorkingDirectory();
						break;

					case "QUIT":
						setDisconnectReason("客户端主动退出 QUIT");
						sendReply(221, "连接已关闭。");
						Util.printGreenColor("客户端已断开连接");
						return;

					default:
						Util.printRedColor("收到未知命令：" + SecurityUtil.sanitizeSingleLine(commandName));
						if (++invalidCommands >= MAX_INVALID_COMMANDS) {
							setDisconnectReason("无效命令过多");
							sendReply(421, "无效命令过多，连接已关闭。");
							return;
						}
						sendReply(502, "不支持该命令。");
						break;
				}
			}

		} catch (SocketTimeoutException e) {
			setDisconnectReason("会话超时");
			Util.printYellowColor("\n会话超时，已断开连接。");
			FileLogger.info("客户端连接超时：" + clientIp + "（上次活动时间：" + lastActivityAt + "）");
		} catch (IOException e) {
			if (closed) return;
			setDisconnectReason("通信异常：" + Util.describe(e));
			Util.printRedColor("\n客户端通信失败：" + Util.describe(e));
		} catch (Exception e) {
			setDisconnectReason("处理异常：" + Util.describe(e));
			Util.printRedColor("\n出错了：" + Util.describe(e));
			FileLogger.error("处理客户端请求失败：" + Util.describe(e));
		} finally {
			close();
		}
	}

	private static String readLineLimited(BufferedReader reader, int maxLength) throws IOException {
		StringBuilder sb = new StringBuilder();
		while (true) {
			int ch = reader.read();
			if (ch == -1) {
				return sb.length() == 0 ? null : sb.toString();
			}
			if (ch == '\n') {
				if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\r') {
					sb.setLength(sb.length() - 1);
				}
				return sb.toString();
			}
			if (sb.length() >= maxLength) {
				throw new IOException("命令长度超过限制。");
			}
			sb.append((char) ch);
		}
	}

	private void applyControlTimeout(boolean authenticated) throws IOException {
		Socket s = controlSocket;
		if (s == null || s.isClosed()) return;
		long timeoutMs;
		if (!authenticated && config.getAuthTimeoutSeconds() > 0) {
			timeoutMs = config.getAuthTimeoutSeconds() * 1000L;
			if (config.getSessionTimeout() > 0) {
				timeoutMs = Math.min(timeoutMs, config.getSessionTimeout());
			}
		} else {
			timeoutMs = config.getSessionTimeout();
		}
		int soTimeout = timeoutMs > 0 ? (int) Math.min(timeoutMs, Integer.MAX_VALUE) : 0;
		s.setSoTimeout(soTimeout);
	}

	ServerConfig getConfig() {
		return config;
	}

	boolean isTlsActive() {
		return tlsActive;
	}

	boolean isDataProtectionRequired() {
		return config.isTlsRequired() || (tlsActive && config.isTlsDataRequired());
	}

	boolean isDataProtectionActive() {
		return dataProtection;
	}

	public String getCurrentDirectory() {
		return currentDirectory;
	}

	public String getCurrentUsername() {
		User user = currentUser;
		return user.getProfile() == null ? "-" : user.getUsername();
	}

	public String getClientAddress() {
		return controlSocket != null && controlSocket.getInetAddress() != null
				? controlSocket.getInetAddress().getHostAddress() : "-";
	}

	public String getTransferType() {
		return transferType;
	}

	public void setCurrentDirectory(String currentDirectory) {
		this.currentDirectory = currentDirectory;
	}

	private void handleUserCommand(String usernameInput) {
		// 切换账号时清理旧会话状态
		if (currentUser != null && currentUser.getProfile() != null) {
			currentUser = new User();
			currentDirectory = root;
			serverFunctions.clearPendingRename();
			closeDataSocket();
			try {
				applyControlTimeout(false);
			} catch (IOException ignored) {}
		}
		if (!SecurityUtil.isValidUsername(usernameInput)) {
			usernameBuffer = null;
			sendReply(530, "用户名或密码错误。");
			return;
		}
		usernameBuffer = usernameInput.trim();
		sendReply(331, "用户名已收到，请输入密码。");
	}

	private void handlePassCommand(String passwordInput) {
		if (usernameBuffer == null) {
			sendReply(530, "用户名或密码错误。");
			return;
		}
		String userAttempt = usernameBuffer;
		usernameBuffer = null;

		String clientIp = getClientAddress();
		if (loginThrottle != null && loginThrottle.isBlocked(clientIp, userAttempt)) {
			sendReply(530, "登录失败次数过多，请稍后再试。");
			FileLogger.logAuthBlocked(clientIp);
			return;
		}

		if (passwordInput == null || passwordInput.isEmpty() || passwordInput.length() > MAX_PASSWORD_LENGTH) {
			if (loginThrottle != null) loginThrottle.recordFailure(clientIp, userAttempt);
			sendReply(530, "用户名或密码错误。");
			FileLogger.logAuth(userAttempt, false);
			return;
		}

		UserInfo info = userStore.findByUsername(userAttempt);
		String hashToCheck = (info != null && info.getPasswordHash() != null && info.getPasswordHash().startsWith("$2"))
				? info.getPasswordHash() : DUMMY_BCRYPT_HASH;
		boolean matched;
		try {
			matched = BCrypt.checkpw(passwordInput, hashToCheck);
		} catch (IllegalArgumentException e) {
			matched = false;
		}
		if (info != null && info.isEnabled() && matched) {
			if (loginThrottle != null) loginThrottle.clear(clientIp, userAttempt);
			currentUser = new User(info.getUsername(), info.getProfile());
			try {
				applyControlTimeout(true);
			} catch (IOException ignored) {}
			sendReply(230, "登录成功。");
			Util.printGreenColor("用户“" + currentUser.getUsername() + "”已登录");
			FileLogger.logAuth(userAttempt, true);
		} else {
			if (loginThrottle != null) loginThrottle.recordFailure(clientIp, userAttempt);
			sendReply(530, "用户名或密码错误。");
			FileLogger.logAuth(userAttempt, false);
		}
	}

	private void handleSiteCommand(String arg) {
		String[] args = arg == null ? new String[0] : arg.trim().split(" ");
		boolean access = args.length == 1 && args[0].equalsIgnoreCase("ACCESS");
		boolean move = args.length == 5 && args[0].equalsIgnoreCase("MOVE");
		if (!access && !move && !(args.length == 5 && args[0].equalsIgnoreCase("COPY"))) {
			sendReply(504, "不支持该 SITE 参数。");
			return;
		}
		// 从复制、剪切到实际粘贴之间，管理员可能已调整权限。
		UserInfo info = userStore.findByUsername(getCurrentUsername());
		if (info == null || !info.isEnabled() || info.getProfile() == null) {
			currentUser = new User();
			serverFunctions.clearPendingRename();
			sendReply(421, "账号已停用或不存在，请重新连接。");
			return;
		}
		currentUser.setProfile(info.getProfile());
		boolean admin = info.getProfile() == UserProfile.ADMINISTRADOR;
		if (access) {
			String flags = admin ? "RW ADMIN" : info.getProfile() == UserProfile.INTERMEDIO ? "RW" : "RO";
			sendReply(200, flags);
		} else if (move ? checkAuthentication(UserProfile.ADMINISTRADOR)
				: checkAuthentication(UserProfile.INTERMEDIO, UserProfile.ADMINISTRADOR)) {
			new FileOperations(this).transfer(args, move, admin);
		}
	}

	private void handleTypeCommand(String type) {
		if (type == null || type.trim().isEmpty()) {
			sendReply(501, "命令参数格式有误。");
			return;
		}
		String norm = type.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
		if (norm.equals("A") || norm.equals("A N")) {
			transferType = "A";
			sendReply(200, "已切换到 ASCII 传输模式。");
		} else if (norm.equals("I") || norm.equals("L 8")) {
			transferType = "I";
			sendReply(200, "已切换到二进制传输模式。");
		} else {
			sendReply(504, "不支持该参数。");
		}
	}

	/** 处理 AUTH TLS 命令，返回 false 时需要立即终止连接。 */
	private boolean handleAuthCommand(String arg) {
		if (arg == null || !arg.equalsIgnoreCase("TLS")) {
			sendReply(504, "AUTH 命令不支持该参数。");
			return true;
		}
		if (tlsActive) {
			sendReply(503, "控制连接已启用 TLS。");
			return true;
		}
		SSLContext ctx = config.getSslContext();
		if (ctx == null) {
			sendReply(502, "尚未配置 TLS。");
			return true;
		}
		sendReply(234, "可以开始 TLS 握手。");
		out.flush();

		SSLSocket sslSocket = null;
		try {
			sslSocket = (SSLSocket) ctx.getSocketFactory().createSocket(
					controlSocket,
					controlSocket.getInetAddress().getHostAddress(),
					controlSocket.getPort(),
					true
			);
			sslSocket.setUseClientMode(false);
			sslSocket.setEnabledProtocols(SecurityUtil.filterTlsProtocols(
					sslSocket.getSupportedProtocols(), config.getTlsProtocols()));
			sslSocket.setEnabledCipherSuites(SecurityUtil.filterCipherSuites(
					sslSocket.getSupportedCipherSuites()));
			sslSocket.setSoTimeout(TLS_HANDSHAKE_TIMEOUT_MS);
			sslSocket.startHandshake();
			in = new BufferedReader(new InputStreamReader(sslSocket.getInputStream(), StandardCharsets.UTF_8));
			out = new PrintWriter(new OutputStreamWriter(sslSocket.getOutputStream(), StandardCharsets.UTF_8), true);
			controlSocket = sslSocket;
			sslSocket = null;
			tlsActive = true;
			applyControlTimeout(currentUser != null && currentUser.getProfile() != null);
			return true;
		} catch (Exception e) {
			FileLogger.error("AUTH TLS 握手失败（" + getClientAddress() + "）：" + Util.describe(e));
			Util.printRedColor("AUTH TLS 握手失败：" + Util.describe(e));
			if (sslSocket != null) {
				closeQuietly(sslSocket);
			}
			return false;
		}
	}

	private void handlePbszCommand(String arg) {
		if (!tlsActive) {
			sendReply(503, "请先执行 AUTH TLS。");
			return;
		}
		if (arg == null || arg.trim().isEmpty()) {
			sendReply(501, "命令参数格式有误。");
			return;
		}
		try {
			long size = Long.parseLong(arg.trim());
			if (size < 0) {
				sendReply(501, "命令参数格式有误。");
				return;
			}
			sendReply(200, "PBSZ=0");
		} catch (NumberFormatException e) {
			sendReply(501, "命令参数格式有误。");
		}
	}

	private void handleProtCommand(String arg) {
		if (!tlsActive) {
			sendReply(503, "请先执行 AUTH TLS。");
			return;
		}
		if (arg == null) {
			sendReply(501, "命令参数格式有误。");
			return;
		}
		if (arg.equalsIgnoreCase("P")) {
			dataProtection = true;
			sendReply(200, "数据连接已启用加密。");
		} else if (arg.equalsIgnoreCase("C")) {
			if (config.isTlsRequired() || config.isTlsDataRequired()) {
				sendReply(534, "当前策略要求数据连接加密。");
				return;
			}
			dataProtection = false;
			sendReply(200, "数据连接已切换为明文传输。");
		} else {
			sendReply(504, "PROT 命令不支持该参数。");
		}
	}

	private boolean openPassiveSocket() throws IOException {
		if (passiveDataSocket != null) {
			closeQuietly(passiveDataSocket);
			passiveDataSocket = null;
		}
		InetAddress bindAddr = config.getBindInetAddress();
		int min = config.getPassivePortMin();
		int max = config.getPassivePortMax();
		if (min > 0 && max >= min) {
			int rangeSize = max - min + 1;
			int startOffset = SECURE_RANDOM.nextInt(rangeSize);
			for (int i = 0; i < rangeSize; i++) {
				int port = min + (startOffset + i) % rangeSize;
				ServerSocket candidate = null;
				try {
					candidate = new ServerSocket();
					candidate.setReuseAddress(true);
					candidate.bind(new InetSocketAddress(bindAddr, port), 1);
					passiveDataSocket = candidate;
					passiveDataPort = port;
					break;
				} catch (IOException ignored) {
					closeQuietly(candidate);
				}
			}
			if (passiveDataSocket == null) {
				FileLogger.warning("被动端口范围 " + min + "-" + max + " 暂时全部占用，已临时回退到系统分配端口。");
			}
		}
		if (passiveDataSocket == null) {
			ServerSocket candidate = new ServerSocket();
			candidate.setReuseAddress(true);
			candidate.bind(new InetSocketAddress(bindAddr, 0), 1);
			passiveDataSocket = candidate;
			passiveDataPort = passiveDataSocket.getLocalPort();
		}
		connectionMode = "PASSIVE";
		return true;
	}

	private void handlePasvCommand() {
		if (isDataProtectionRequired() && !dataProtection) {
			sendReply(534, "请先发送 PBSZ 0 和 PROT P 启用数据连接加密。");
			return;
		}
		try {
			openPassiveSocket();

			String advertised = config.getPassivePublicIp();
			if (advertised == null || advertised.isEmpty()) {
				InetAddress local = controlSocket.getLocalAddress();
				if (local instanceof Inet4Address) {
					advertised = local.getHostAddress();
				} else {
					byte[] raw = local.getAddress();
					if (raw.length == 16 && SecurityUtil.isValidIpv4(local.getHostAddress())) {
						advertised = local.getHostAddress();
					} else {
						advertised = "127.0.0.1";
					}
				}
			}
			passiveDataIp = advertised;

			int p1 = passiveDataPort / 256;
			int p2 = passiveDataPort % 256;
			sendReply(227, "Entering Passive Mode (" + passiveDataIp.replace(".", ",") + "," + p1 + "," + p2 + ")");
			System.out.println("被动模式监听地址：" + passiveDataIp + "，端口：" + passiveDataPort);
		} catch (IOException e) {
			sendReply(425, "无法建立数据连接。");
		}
	}

	private void handleEpsvCommand(String arg) {
		if (isDataProtectionRequired() && !dataProtection) {
			sendReply(534, "请先发送 PBSZ 0 和 PROT P 启用数据连接加密。");
			return;
		}
		if (arg != null && !arg.trim().isEmpty()) {
			String norm = arg.trim().toUpperCase(Locale.ROOT);
			if (norm.equals("ALL")) {
				sendReply(200, "EPSV ALL ok.");
				return;
			}
			if (norm.equals("2")) {
				InetAddress local = controlSocket.getLocalAddress();
				if (local instanceof Inet4Address) {
					sendReply(522, "Network protocol not supported, use (1)");
					return;
				}
			} else if (!norm.equals("1")) {
				sendReply(522, "Network protocol not supported, use (1)");
				return;
			}
		}
		try {
			openPassiveSocket();
			sendReply(229, "Entering Extended Passive Mode (|||" + passiveDataPort + "|)");
			System.out.println("扩展被动模式端口：" + passiveDataPort);
		} catch (IOException e) {
			sendReply(425, "无法建立数据连接。");
		}
	}

	private void handlePortCommand(String address) {
		if (!config.isActiveModeAllowed()) {
			sendReply(502, "当前配置已禁用主动模式，请使用被动模式。");
			return;
		}
		if (isDataProtectionRequired() && !dataProtection) {
			sendReply(534, "请先发送 PBSZ 0 和 PROT P 启用数据连接加密。");
			return;
		}
		if (address == null || address.isEmpty()) {
			sendReply(501, "命令参数格式有误。");
			return;
		}
		String[] addressParts = address.split(",", -1);
		if (addressParts.length != 6) {
			sendReply(501, "命令参数格式有误。");
			return;
		}
		try {
			int[] octets = new int[4];
			for (int i = 0; i < 4; i++) {
				String s = addressParts[i].trim();
				if (!s.matches("[0-9]{1,3}")) {
					sendReply(501, "命令参数格式有误。");
					return;
				}
				octets[i] = Integer.parseInt(s);
				if (octets[i] < 0 || octets[i] > 255) {
					sendReply(501, "命令参数格式有误。");
					return;
				}
			}
			String candidateIp = octets[0] + "." + octets[1] + "." + octets[2] + "." + octets[3];
			int p1 = Integer.parseInt(addressParts[4].trim());
			int p2 = Integer.parseInt(addressParts[5].trim());
			if (p1 < 0 || p1 > 255 || p2 < 0 || p2 > 255) {
				sendReply(501, "命令参数格式有误。");
				return;
			}
			int candidatePort = p1 * 256 + p2;
			if (candidatePort < 1024 || candidatePort > 65535) {
				sendReply(501, "端口号须在 1024 到 65535 之间。");
				return;
			}
			InetAddress targetAddr = InetAddress.getByName(candidateIp);
			InetAddress clientAddr = controlSocket.getInetAddress();
			if (!SecurityUtil.sameHost(targetAddr, clientAddr)
					|| targetAddr.isMulticastAddress()
					|| targetAddr.isAnyLocalAddress()) {
				sendReply(503, "PORT 命令中的 IP 必须与客户端地址一致。");
				FileLogger.logAudit(getCurrentUsername(), getClientAddress(), "PORT_DENIED", candidateIp + ":" + candidatePort);
				return;
			}
			activeDataIp = candidateIp;
			activeDataPort = candidatePort;
		} catch (Exception e) {
			sendReply(501, "命令参数格式有误。");
			return;
		}
		connectionMode = "ACTIVE";
		sendReply(200, "PORT 命令执行成功。");
		System.out.println("主动模式连接地址：" + activeDataIp + "，端口：" + activeDataPort);
	}

	private void handleSizeCommand(String pathArg) {
		if (pathArg == null || pathArg.trim().isEmpty()) {
			sendReply(501, "命令参数格式有误。");
			return;
		}
		File file = serverFunctions.resolvePathToFile(pathArg.trim());
		if (file == null || !file.exists()) {
			sendReply(550, "找不到文件或无权访问。");
			return;
		}
		if (!file.isFile()) {
			sendReply(550, "目标不是普通文件。");
			return;
		}
		sendReply(213, String.valueOf(file.length()));
	}

	private void handleMdtmCommand(String pathArg) {
		if (pathArg == null || pathArg.trim().isEmpty()) {
			sendReply(501, "命令参数格式有误。");
			return;
		}
		File file = serverFunctions.resolvePathToFile(pathArg.trim());
		if (file == null || !file.exists()) {
			sendReply(550, "找不到文件或无权访问。");
			return;
		}
		if (!file.isFile()) {
			sendReply(550, "目标不是普通文件。");
			return;
		}
		java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyyMMddHHmmss");
		fmt.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
		sendReply(213, fmt.format(new java.util.Date(file.lastModified())));
	}

	String rootDirectory() { return root; }

	long connectedAt() { return connectedAt; }
	long lastActivityAt() { return lastActivityAt; }
	int clientPort() { return controlSocket.getPort(); }
	boolean isClosed() { return closed; }

	void setDisconnectReason(String reason) {
		if (disconnectReason == null && reason != null && !reason.trim().isEmpty()) {
			disconnectReason = reason.trim();
		}
	}

	String getDisconnectReason() {
		return disconnectReason != null ? disconnectReason : (closed ? "服务端主动关闭" : null);
	}

	void close() {
		closed = true;
		closeQuietly(controlSocket);
		closeQuietly(passiveDataSocket);
		closeQuietly(dataConnection);
	}

	private static void closeQuietly(java.io.Closeable socket) {
		if (socket != null) try { socket.close(); } catch (IOException ignored) {}
	}

	protected Socket getDataSocket() throws IOException {
		if (isDataProtectionRequired() && !dataProtection) {
			throw new IOException("数据连接必须启用加密（PROT P）。");
		}
		Socket dataSocket;
		synchronized (this) {
			if ("PASSIVE".equals(connectionMode)) {
				if (passiveDataSocket == null) {
					throw new IOException("被动模式尚未初始化。");
				}
				passiveDataSocket.setSoTimeout(DATA_CONNECT_TIMEOUT_MS);
				dataSocket = passiveDataSocket.accept();
				if (config.isPassiveIpCheck()
						&& !SecurityUtil.sameHost(dataSocket.getInetAddress(), controlSocket.getInetAddress())) {
					String rogueIp = dataSocket.getInetAddress().getHostAddress();
					closeQuietly(dataSocket);
					FileLogger.logAudit(getCurrentUsername(), getClientAddress(), "DATA_IP_DENIED", rogueIp);
					throw new IOException("数据连接来源地址与控制连接不匹配。");
				}
				dataConnection = dataSocket;
			} else if ("ACTIVE".equals(connectionMode)) {
				if (!config.isActiveModeAllowed()) {
					throw new IOException("主动模式已禁用。");
				}
				if (activeDataIp == null || activeDataPort == null || activeDataPort == 0) {
					throw new IOException("主动模式尚未初始化。");
				}
				dataConnection = new Socket();
				dataConnection.connect(new InetSocketAddress(activeDataIp, activeDataPort), DATA_CONNECT_TIMEOUT_MS);
				dataSocket = dataConnection;
			} else {
				throw new IOException("传输模式无效。");
			}
		}
		if (controlSocket.isClosed()) {
			closeQuietly(dataSocket);
			throw new IOException("连接已关闭。");
		}
		dataSocket.setSoTimeout(DATA_IO_TIMEOUT_MS);
		if (dataProtection && config.getSslContext() != null) {
			SSLSocket sslData = null;
			try {
				sslData = (SSLSocket) config.getSslContext().getSocketFactory().createSocket(
						dataSocket,
						dataSocket.getInetAddress().getHostAddress(),
						dataSocket.getPort(),
						true
				);
				sslData.setUseClientMode(false);
				sslData.setEnabledProtocols(SecurityUtil.filterTlsProtocols(
						sslData.getSupportedProtocols(), config.getTlsProtocols()));
				sslData.setEnabledCipherSuites(SecurityUtil.filterCipherSuites(
						sslData.getSupportedCipherSuites()));
				sslData.setSoTimeout(TLS_HANDSHAKE_TIMEOUT_MS);
				sslData.startHandshake();
				sslData.setSoTimeout(DATA_IO_TIMEOUT_MS);
				synchronized (this) {
					dataConnection = sslData;
				}
				return sslData;
			} catch (IOException | RuntimeException e) {
				closeQuietly(sslData != null ? sslData : dataSocket);
				throw e;
			}
		}
		return dataSocket;
	}

	protected void closeDataSocket() {
		synchronized (this) {
			if (dataConnection != null) {
				closeQuietly(dataConnection);
				dataConnection = null;
			}
			if (passiveDataSocket != null) {
				closeQuietly(passiveDataSocket);
				passiveDataSocket = null;
			}
		}
	}

	protected void sendReply(int code, String message) {
		out.print(code + " " + SecurityUtil.sanitizeSingleLine(message) + "\r\n");
		out.flush();
	}

	private void sendReplyMultilineStart(int code, String line) {
		out.print(code + "-" + SecurityUtil.sanitizeSingleLine(line) + "\r\n");
		out.flush();
	}

	private void sendReplyMultilineBody(String line) {
		out.print(SecurityUtil.sanitizeSingleLine(line) + "\r\n");
		out.flush();
	}

	private boolean checkAuthentication(UserProfile... allowedProfiles) {
		if (currentUser == null || currentUser.getProfile() == null) {
			Util.printRedColor("用户尚未登录");
			sendReply(530, "请先登录。");
			return false;
		}
		for (UserProfile allowed : allowedProfiles) {
			if (currentUser.getProfile().equals(allowed)) {
				return true;
			}
		}
		sendReply(550, "权限不足。");
		FileLogger.logAudit(getCurrentUsername(), getClientAddress(), "PERM_DENIED",
				command != null ? command.split(" ", 2)[0].toUpperCase(Locale.ROOT) : "");
		Util.printRedColor("当前用户无权执行该操作");
		return false;
	}
}