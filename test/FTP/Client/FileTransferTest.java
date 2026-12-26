package FTP.Client;

import FTP.Server.*;
import FTP.Util.FileLogger;
import org.apache.commons.net.ftp.FTPFile;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.mindrot.jbcrypt.BCrypt;

import java.io.IOException;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class FileTransferTest {
    @TempDir Path root;
    private static final String HASH = BCrypt.hashpw("test", BCrypt.gensalt(4));
    private final ServerConfig config = new ServerConfig();
    private final RemoteFiles session = new RemoteFiles(false);
    private volatile UserProfile role = UserProfile.ADMINISTRADOR;
    private ServerSocket listener;
    private Thread worker;

    @BeforeAll static void disableTestLogs() { FileLogger.setEnabled(false); }
    @AfterAll static void restoreLogs() { FileLogger.setEnabled(true); }

    @BeforeEach void start() throws Exception {
        config.setRootDirectory(root.toString());
        config.setPassivePortRange(0, 0);
        listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        worker = new Thread(() -> {
            try {
                new FtpClientHandler(listener.accept(), config, null,
                        name -> new UserInfo(name, HASH, role, true)).run();
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
        worker.start();
        session.connect("127.0.0.1", listener.getLocalPort(), "tester", "test", true);
        Files.createDirectory(root.resolve("目标"));
        Files.write(root.resolve("a b.txt"), new byte[]{1, 2});
    }

    @AfterEach void close() throws Exception {
        session.close();
        listener.close();
        worker.join(3000);
        assertFalse(worker.isAlive());
    }

    private FileTransfer select(boolean move, String... names) throws IOException {
        List<FTPFile> list = new ArrayList<>();
        for (FTPFile file : session.list()) {
            if (Arrays.asList(names).contains(file.getName())) list.add(file);
        }
        assertEquals(names.length, list.size());
        return new FileTransfer(session.path(), list, move);
    }

    private FileTransfer.Plan prepare(FileTransfer files, String folder) throws IOException {
        FileTransfer.Plan plan = files.new Plan(folder);
        plan.check(session);
        assertTrue(plan.choose((name, replace) -> fail("意外重名 " + name)));
        return plan;
    }

    @Test void copyTwiceThenMoveMultiple() throws IOException {
        Files.createDirectories(root.resolve("资料/空目录"));
        Files.write(root.resolve("资料/文档"), new byte[]{3});
        FileTransfer copy = select(false, "a b.txt");
        prepare(copy, "/").execute(session);
        prepare(copy, "/").execute(session);
        assertTrue(Files.exists(root.resolve("a b - 副本 (2).txt")));
        prepare(select(false,"资料"), "/").execute(session);
        assertTrue(Files.isDirectory(root.resolve("资料 - 副本/空目录")));
        assertEquals(3, Files.readAllBytes(root.resolve("资料 - 副本/文档"))[0]);
        FileTransfer cut = select(true, "资料", "a b.txt");
        assertFalse(cut.accepts("/资料/空目录"));
        assertFalse(cut.accepts("/"));
        assertTrue(cut.accepts("/资料 - 副本"));
        session.go("/目标");
        FileTransfer.Plan plan = prepare(cut, "/目标");
        assertTrue(Files.exists(root.resolve("a b.txt")));
        plan.execute(session);
        assertNull(plan.remaining());
        assertFalse(Files.exists(root.resolve("a b.txt")));
        assertTrue(Files.exists(root.resolve("目标/资料/文档")));
        assertEquals("/目标", session.path());
    }

    @Test void preventStaleCutBeforeAndAfterPreflight() throws IOException {
        Files.write(root.resolve("first"), new byte[]{1});
        FileTransfer cut = select(true, "a b.txt", "first");
        Files.move(root.resolve("a b.txt"), root.resolve("renamed"));
        assertThrows(IOException.class, () -> prepare(cut, "/目标"));
        Files.write(root.resolve("a b.txt"), new byte[]{9, 9});
        assertThrows(IOException.class, () -> prepare(cut, "/目标"));
        FileTransfer.Plan plan = prepare(select(true, "a b.txt"), "/目标");
        Files.delete(root.resolve("a b.txt"));
        assertThrows(IOException.class, () -> plan.execute(session));
        assertFalse(Files.exists(root.resolve("目标/a b.txt")));
    }

    @Test void collisionAndConcurrentReplacement() throws IOException {
        Path dest = root.resolve("目标/a b.txt");
        Files.write(dest, new byte[]{7});
        FileTransfer cut = select(true, "a b.txt");
        FileTransfer.Plan plan = cut.new Plan("/目标");
        plan.check(session);
        assertFalse(plan.choose((name, replace) -> FileTransfer.Choice.CANCEL));
        assertTrue(plan.choose((name, replace) -> FileTransfer.Choice.REPLACE));
        Files.write(dest, new byte[]{8, 9, 10});
        assertThrows(IOException.class, () -> plan.execute(session));
        assertEquals(8, Files.readAllBytes(dest)[0]);
        assertTrue(Files.exists(root.resolve("a b.txt")));
        plan.check(session);
        assertTrue(plan.choose((name, replace) -> FileTransfer.Choice.REPLACE));
        plan.execute(session);
        assertEquals(1, Files.readAllBytes(dest)[0]);
    }

    @Test void permissionsRecheckedOnServerAndClient() throws IOException {
        FileTransfer.Plan plan = prepare(select(true, "a b.txt"), "/目标");
        role = UserProfile.INTERMEDIO;
        assertThrows(IOException.class, () -> plan.execute(session));
        assertFalse(select(true, "a b.txt").allowed(session));
        assertFalse(select(false, "目标").allowed(session));
        assertTrue(select(false, "a b.txt").allowed(session));
        prepare(select(false, "a b.txt"), "/目标").execute(session);
        role = UserProfile.BASICO;
        assertFalse(select(false, "a b.txt").allowed(session));
    }

    @Test void failureAfterOneMoveRetainsOnlyUnfinishedItems() throws IOException {
        Files.write(root.resolve("z.txt"), new byte[]{2});
        FileTransfer.Plan plan = prepare(select(true, "a b.txt", "z.txt"), "/目标");
        Files.write(root.resolve("目标/z.txt"), new byte[]{3});
        assertThrows(IOException.class, () -> plan.execute(session));
        assertEquals(1, plan.count());
        assertTrue(plan.remaining().contains("/z.txt"));
        assertFalse(plan.remaining().contains("/a b.txt"));
        assertTrue(Files.exists(root.resolve("目标/a b.txt")));
        assertEquals(3, Files.readAllBytes(root.resolve("目标/z.txt"))[0]);
        assertEquals(2, Files.readAllBytes(root.resolve("z.txt"))[0]);
    }

    @Test void disappearingTargetDoesNotConsumeCut() throws IOException {
        FileTransfer cut = select(true, "a b.txt");
        FileTransfer.Plan plan = cut.new Plan("/目标");
        Files.delete(root.resolve("目标"));
        assertThrows(IOException.class, () -> plan.check(session));
        assertSame(cut, plan.remaining());
        assertTrue(Files.exists(root.resolve("a b.txt")));
    }

    @Test void skipAndKeepBoth() throws IOException {
        Files.write(root.resolve("目标/a b.txt"), new byte[]{3});
        FileTransfer cut = select(true, "a b.txt");
        FileTransfer.Plan plan = cut.new Plan("/目标");
        plan.check(session);
        assertFalse(plan.choose((name, replace) -> FileTransfer.Choice.SKIP));
        assertSame(cut, plan.remaining());
        assertTrue(plan.choose((name, replace) -> FileTransfer.Choice.KEEP_BOTH));
        plan.execute(session);
        assertEquals(3, Files.readAllBytes(root.resolve("目标/a b.txt"))[0]);
        assertEquals(1, Files.readAllBytes(root.resolve("目标/a b - 副本.txt"))[0]);
    }

    @Test void noRecursiveTargetsOrPartialCopies() throws IOException {
        Files.createDirectories(root.resolve("src/sub"));
        Files.write(root.resolve("src/sub/large"), new byte[1024 * 1024 + 1]);
        FTPFile dir = Arrays.stream(session.list()).filter(f -> "src".equals(f.getName())).findFirst().get();
        assertThrows(IOException.class, () -> session.transfer(false, "/src", dir, "/src/sub/copy", null));
        assertThrows(IOException.class, () -> session.transfer(true, "/src", dir, "/../bad", null));
        config.setMaxUploadMb(1);
        FileTransfer.Plan plan = prepare(select(false, "src"), "/目标");
        assertThrows(IOException.class, () -> plan.execute(session));
        try (Stream<Path> contents = Files.list(root.resolve("目标"))) {
            assertEquals(0, contents.count());
        }
    }
}
