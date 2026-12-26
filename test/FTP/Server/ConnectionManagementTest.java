package FTP.Server;

import FTP.Util.FileLogger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ConnectionManagementTest {
    @TempDir Path root;

    @Test void rulesSupportMutuallyExclusiveAllowAndBlockModes() throws Exception {
        ServerConfig config = new ServerConfig();
        config.setIpAllowlist("127.0.0.0/8,2001:db8::/32");
        config.setIpBlocklist("127.0.0.2,2001:db8::2");

        config.setIpFilterMode(ServerConfig.IP_FILTER_NONE);
        assertTrue(config.allows("127.0.0.2"));
        assertTrue(config.allows("192.168.0.1"));

        config.setIpFilterMode(ServerConfig.IP_FILTER_ALLOW);
        assertTrue(config.allows("127.0.0.1"));
        assertTrue(config.allows("127.0.0.2"));
        assertTrue(config.allows("2001:db8::1"));
        assertFalse(config.allows("192.168.0.1"));

        config.setIpFilterMode(ServerConfig.IP_FILTER_BLOCK);
        assertTrue(config.allows("127.0.0.1"));
        assertFalse(config.allows("127.0.0.2"));
        assertTrue(config.allows("2001:db8::1"));
        assertFalse(config.allows("2001:db8::2"));
        assertTrue(config.allows("192.168.0.1"));

        assertThrows(IOException.class, () -> ServerConfig.validateIpRules(ServerConfig.IP_FILTER_ALLOW, "", ""));
        assertThrows(IOException.class, () -> ServerConfig.validateIpRules(ServerConfig.IP_FILTER_ALLOW, " , ", ""));
        assertThrows(IOException.class, () -> ServerConfig.validateIpRules(ServerConfig.IP_FILTER_BLOCK, "", ""));
        assertThrows(IOException.class, () -> ServerConfig.validateIpRules(ServerConfig.IP_FILTER_BLOCK, "", " , "));
        assertDoesNotThrow(() -> ServerConfig.validateIpRules(ServerConfig.IP_FILTER_NONE, "", ""));
        assertThrows(IOException.class, () -> ServerConfig.validateIpRules(ServerConfig.IP_FILTER_ALLOW, "127.0.0.1/33", ""));
        assertThrows(IOException.class, () -> ServerConfig.validateIpRules(ServerConfig.IP_FILTER_BLOCK, "", "example.org"));
        assertEquals(Arrays.asList("::1", "192.0.2.0/24"), new ArrayList<>(
                IpRulesDialog.entries("::1\r\n192.0.2.0/24，::1")));
    }

    @Test void kickOnlyChosenSessionThenApplyRulesToExistingAndNewClients() throws Exception {
        ServerConfig config = new ServerConfig();
        config.setUsersDatabase("");
        config.setUsersFile(Files.createFile(root.resolve("accounts")).toString());
        config.setRootDirectory(root.toString());
        try (ServerSocket port = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            config.setControlPort(port.getLocalPort());
        }
        FtpServer server = new FtpServer();
        CountDownLatch opened = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        FileLogger.setEnabled(false);
        Future<?> serving = executor.submit(() -> {
            server.serve(config, opened::countDown);
            return null;
        });
        try {
            assertTrue(opened.await(5, TimeUnit.SECONDS));
            try (Socket one = connect(config); Socket two = connect(config)) {
                BufferedReader first = reader(one), second = reader(two);
                assertTrue(first.readLine().startsWith("220"));
                assertTrue(second.readLine().startsWith("220"));
                assertEquals(2, server.currentClients().size());
                FtpClientHandler target = server.currentClients().stream()
                        .filter(c -> c.clientPort() == two.getLocalPort()).findFirst().get();
                assertTrue(server.kick(target));
                assertFalse(server.kick(target));
                assertNull(second.readLine());
                one.getOutputStream().write("NOOP\r\n".getBytes(StandardCharsets.UTF_8));
                assertTrue(first.readLine().startsWith("200"));
                config.setIpBlocklist("127.0.0.1");
                config.setIpFilterMode(ServerConfig.IP_FILTER_BLOCK);
                assertEquals(1, server.enforceIpRules(config));
                assertNull(first.readLine());
                try (Socket denied = connect(config)) {
                    assertTrue(reader(denied).readLine().startsWith("421"));
                }
                config.setIpFilterMode(ServerConfig.IP_FILTER_NONE);
                try (Socket accepted = connect(config)) {
                    assertTrue(reader(accepted).readLine().startsWith("220"));
                }
            }
        } finally {
            server.stop();
            executor.shutdown();
            FileLogger.setEnabled(true);
            serving.get(5, TimeUnit.SECONDS);
        }
    }

    @Test void rmdReturns550ForNonEmptyDirectoryAndRecordsDisconnectReason() throws Exception {
        Path folder = Files.createDirectory(root.resolve("nonempty"));
        Path file = Files.write(folder.resolve("item.txt"), "hello".getBytes(StandardCharsets.UTF_8));

        ServerConfig config = new ServerConfig();
        config.setRootDirectory(root.toString());
        config.setPassivePortRange(0, 0);
        String hash = org.mindrot.jbcrypt.BCrypt.hashpw("pw", org.mindrot.jbcrypt.BCrypt.gensalt(4));
        FileLogger.setEnabled(false);
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            AtomicReference<FtpClientHandler> holder = new AtomicReference<>();
            ExecutorService exec = Executors.newSingleThreadExecutor();
            Future<?> task = exec.submit(() -> {
                try {
                    FtpClientHandler handler = new FtpClientHandler(listener.accept(), config, null,
                            name -> new UserInfo(name, hash, UserProfile.ADMINISTRADOR, true));
                    holder.set(handler);
                    handler.run();
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            });
            try (Socket client = new Socket("127.0.0.1", listener.getLocalPort())) {
                client.setSoTimeout(5000);
                BufferedReader in = reader(client);
                PrintWriter out = new PrintWriter(
                        new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8), true);
                assertTrue(in.readLine().startsWith("220"));
                out.print("USER admin\r\n");
                out.flush();
                assertTrue(in.readLine().startsWith("331"));
                out.print("PASS pw\r\n");
                out.flush();
                assertTrue(in.readLine().startsWith("230"));

                out.print("RMD nonempty\r\n");
                out.flush();
                assertTrue(in.readLine().startsWith("550"));

                Files.delete(file);
                out.print("RMD nonempty\r\n");
                out.flush();
                assertTrue(in.readLine().startsWith("250"));

                out.print("QUIT\r\n");
                out.flush();
                assertTrue(in.readLine().startsWith("221"));
            } finally {
                task.get(5, TimeUnit.SECONDS);
                exec.shutdown();
            }
            assertEquals("客户端主动退出 QUIT", holder.get().getDisconnectReason());
        } finally {
            FileLogger.setEnabled(true);
        }
    }

    private static Socket connect(ServerConfig config) throws IOException {
        Socket socket = new Socket("127.0.0.1", config.getControlPort());
        socket.setSoTimeout(5000);
        return socket;
    }

    private static BufferedReader reader(Socket socket) throws IOException {
        return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
    }
}
