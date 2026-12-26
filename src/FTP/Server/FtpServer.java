package FTP.Server;

import FTP.Util.FileLogger;
import FTP.Util.SecurityUtil;
import FTP.Util.Util;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** 服务器窗口使用的 FTP 监听器。每次启动使用独立的配置和会话。 */
public class FtpServer {
    static final String USERS_FILE = "files" + File.separator + "users" + File.separator + "users.txt";
    private final Set<FtpClientHandler> clients = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, AtomicInteger> activeByIp = new ConcurrentHashMap<>();
    private volatile ServerSocket listener;
    private volatile boolean stopping;

    public static void main(String[] args) {
        ServerGUI.launch();
    }

    private UserStore openUsers(ServerConfig config) throws IOException, SQLException {
        String db = config.getUsersDatabase();
        if (!db.isEmpty()) {
            File parent = new File(db).getAbsoluteFile().getParentFile();
            if (parent != null) {
                java.nio.file.Files.createDirectories(parent.toPath());
                SecurityUtil.restrictToOwner(parent.toPath(), true);
            }
            SqliteUserStore store = new SqliteUserStore(db);
            store.initSchema();
            return store;
        }
        File usersFile = new File(config.getUsersFile());
        if (!usersFile.isFile())
            throw new IOException("找不到用户文件 " + config.getUsersFile());
        SecurityUtil.restrictToOwner(usersFile.toPath(), false);
        return new FileUserStore(config.getUsersFile());
    }

    /** 阻塞至关闭监听。成功绑定端口后才通知窗口。 */
    public void serve(ServerConfig config, Runnable started) throws IOException, SQLException {
        if (!new File(config.getRootDirectory()).isDirectory())
            throw new IOException("找不到共享目录 " + config.getRootDirectory());
        if (config.getControlPort() < 1 || config.getControlPort() > 65535 || config.getMaxConnections() < 1)
            throw new IOException("请检查控制端口和最大连接数。");
        UserStore users = openUsers(config);
        FileLogger.initialize();
        FileLogger.setVerbose(config.isVerboseLogging());
        FileLogger.setRotation(config.getLogMaxSizeBytes(), config.getLogMaxBackupFiles());
        LoginThrottle throttle = new LoginThrottle(
                config.isAuthThrottleEnabled(),
                config.getAuthMaxAttempts(),
                config.getAuthLockoutMinutes());
        ExecutorService pool = Executors.newFixedThreadPool(config.getMaxConnections());
        Semaphore limit = new Semaphore(config.getMaxConnections());
        InetAddress bindAddr = config.getBindInetAddress();
        try (ServerSocket socket = new ServerSocket(config.getControlPort(), 50, bindAddr)) {
            listener = socket;
            if (stopping) return;
            String message = "FTP 服务端已启动，监听 " + config.getBindAddress() + ":" + socket.getLocalPort();
            Util.printGreenColor(message);
            FileLogger.info(message);
            started.run();
            while (!stopping) {
                Socket client = socket.accept();
                String clientIp = client.getInetAddress().getHostAddress();
                if (stopping) {
                    closeQuietly(client);
                    continue;
                }
                if (!config.allows(clientIp)) {
                    reject(client, "421 当前地址被拒绝访问。\r\n");
                    FileLogger.logAudit("-", clientIp, "IP_DENIED", "CONNECT");
                    continue;
                }
                if (!tryAcquireIpSlot(clientIp, config.getMaxConnectionsPerIp())) {
                    reject(client, "421 来自该地址的连接数已达上限。\r\n");
                    FileLogger.warning("已拒绝超限连接（单 IP）：" + clientIp);
                    continue;
                }
                if (!limit.tryAcquire()) {
                    releaseIpSlot(clientIp);
                    reject(client, "421 暂时无法连接，请稍后重试。\r\n");
                    FileLogger.warning("已拒绝连接（总连接数已满）：" + clientIp);
                    continue;
                }
                try {
                    FtpClientHandler handler = new FtpClientHandler(client, config, throttle, users);
                    clients.add(handler);
                    FileLogger.logConnection(clientIp);
                    pool.execute(() -> {
                        try {
                            // 入队时名单可能刚好改变，注册后再检查一次。
                            if (stopping) {
                                handler.setDisconnectReason("服务端停止");
                            } else if (!config.allows(clientIp)) {
                                handler.setDisconnectReason("IP 访问规则拒绝");
                            } else if (!handler.isClosed()) {
                                handler.run();
                            }
                        } finally {
                            handler.close();
                            clients.remove(handler);
                            limit.release();
                            releaseIpSlot(clientIp);
                            FileLogger.logDisconnection(handler.getCurrentUsername(), clientIp, handler.getDisconnectReason());
                        }
                    });
                } catch (IOException e) {
                    limit.release();
                    releaseIpSlot(clientIp);
                    closeQuietly(client);
                    FileLogger.error("初始化连接失败，" + Util.describe(e));
                }
            }
        } catch (SocketException ex) {
            if (!stopping) throw ex;
        } finally {
            stop();
            pool.shutdown();
            try {
                if (!pool.awaitTermination(10, TimeUnit.SECONDS)) pool.shutdownNow();
            } catch (InterruptedException e) {
                pool.shutdownNow();
                Thread.currentThread().interrupt();
            }
            if (listener != null) FileLogger.info("FTP 服务端已停止。");
        }
    }

    private boolean tryAcquireIpSlot(String ip, int maxPerIp) {
        if (maxPerIp <= 0) return true;
        AtomicInteger counter = activeByIp.computeIfAbsent(ip, k -> new AtomicInteger());
        while (true) {
            int cur = counter.get();
            if (cur >= maxPerIp) return false;
            if (counter.compareAndSet(cur, cur + 1)) return true;
        }
    }

    private void releaseIpSlot(String ip) {
        AtomicInteger counter = activeByIp.get(ip);
        if (counter != null && counter.decrementAndGet() <= 0) {
            activeByIp.remove(ip, counter);
        }
    }

    private static void reject(Socket client, String reply) {
        try (Socket rejected = client) {
            rejected.setSoTimeout(3000);
            rejected.getOutputStream().write(reply.getBytes(StandardCharsets.UTF_8));
            rejected.getOutputStream().flush();
        } catch (IOException ignored) {}
    }

    private static void closeQuietly(Socket client) {
        try {
            client.close();
        } catch (IOException ignored) {}
    }

    List<FtpClientHandler> currentClients() {
        List<FtpClientHandler> result = new ArrayList<>(clients);
        result.removeIf(FtpClientHandler::isClosed);
        result.sort(Comparator.comparingLong(FtpClientHandler::connectedAt)
                .thenComparingInt(FtpClientHandler::clientPort));
        return result;
    }

    boolean kick(FtpClientHandler client) {
        return kick(client, "管理员断开");
    }

    private boolean kick(FtpClientHandler client, String reason) {
        if (!clients.contains(client) || client.isClosed()) return false;
        client.setDisconnectReason(reason);
        client.close();
        FileLogger.logAudit(client.getCurrentUsername(), client.getClientAddress(), "KICK",
                "port=" + client.clientPort());
        return true;
    }

    int enforceIpRules(ServerConfig config) {
        int disconnected = 0;
        for (FtpClientHandler client : currentClients()) {
            if (!config.allows(client.getClientAddress()) && kick(client, "IP 访问规则拒绝")) disconnected++;
        }
        return disconnected;
    }

    public int connections() {
        return (int) clients.stream().filter(client -> !client.isClosed()).count();
    }

    public void stop() {
        stopping = true;
        if (listener != null) try {
            listener.close();
        } catch (IOException ignored) {}
        for (FtpClientHandler client : clients) {
            client.setDisconnectReason("服务端停止");
            client.close();
        }
    }
}
