package FTP.Server;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ServerLogReaderTest {
    @TempDir Path dir;

    private static String logLine(int idx, String suffix) {
        int sec = idx % 60;
        int min = (idx / 60) % 60;
        return String.format("[2026-12-27 03:%02d:%02d] [信息] 中文日志条目 #%04d %s", min, sec, idx, suffix);
    }

    private static void writeUtf8(Path path, String content, boolean append) throws IOException {
        if (append) {
            Files.write(path, content.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } else {
            Files.write(path, content.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test void paginatesBackwardAcrossUtf8ChunksWithoutGapsOrDuplicates() throws Exception {
        Path log = dir.resolve("ftp-server.log");
        StringBuilder sb = new StringBuilder();
        int total = 120;
        for (int i = 0; i < total; i++) {
            // Mix CRLF and LF plus empty/malformed lines.
            if (i == 0 || i == 40) sb.append("\n");
            if (i == 55) sb.append("malformed line without timestamp\r\n");
            sb.append(logLine(i, "内容测试-路径/子目录")).append(i % 2 == 0 ? "\r\n" : "\n");
        }
        writeUtf8(log, sb.toString(), false);

        // Use minimal chunkSize (256 bytes) to force frequent mid-line and mid-UTF8 splits.
        ServerLogReader reader = new ServerLogReader(log.toFile(), 256);
        List<String[]> collected = new ArrayList<>();
        ServerLogReader.PageResult page = reader.readLatest(17);
        collected.addAll(page.rows);
        assertEquals(17, page.rows.size());
        assertTrue(page.hasMore);

        while (page.hasMore) {
            page = reader.readOlder(page.cursor, page.tail, 17);
            assertFalse(page.stale);
            collected.addAll(page.rows);
        }

        assertEquals(total, collected.size());
        for (int i = 0; i < total; i++) {
            int expectedIdx = total - 1 - i;
            assertEquals("信息", collected.get(i)[1]);
            assertTrue(collected.get(i)[2].contains(String.format("#%04d", expectedIdx)),
                    "Mismatch at row " + i + ": " + collected.get(i)[2]);
            assertTrue(collected.get(i)[2].endsWith("内容测试-路径/子目录"));
        }
    }

    @Test void spansRotatedBackupFilesAndSkipsEmptyBackup() throws Exception {
        Path base = dir.resolve("ftp-server.log");
        Path b1 = dir.resolve("ftp-server.log.1");
        Path b2 = dir.resolve("ftp-server.log.2");
        Path b3 = dir.resolve("ftp-server.log.3");

        // b3 oldest (0..9), b2 empty, b1 middle (10..19), base newest (20..24)
        StringBuilder s3 = new StringBuilder();
        for (int i = 0; i < 10; i++) s3.append(logLine(i, "b3")).append('\n');
        writeUtf8(b3, s3.toString(), false);
        writeUtf8(b2, "", false);

        StringBuilder s1 = new StringBuilder();
        for (int i = 10; i < 20; i++) s1.append(logLine(i, "b1")).append('\n');
        writeUtf8(b1, s1.toString(), false);

        StringBuilder s0 = new StringBuilder();
        for (int i = 20; i < 25; i++) s0.append(logLine(i, "active")).append('\n');
        writeUtf8(base, s0.toString(), false);

        ServerLogReader reader = new ServerLogReader(base.toFile(), 256);
        List<String[]> collected = new ArrayList<>();
        ServerLogReader.PageResult page = reader.readLatest(8);
        collected.addAll(page.rows);
        assertTrue(page.hasMore);

        while (page.hasMore) {
            page = reader.readOlder(page.cursor, page.tail, 8);
            assertFalse(page.stale);
            collected.addAll(page.rows);
        }

        assertEquals(25, collected.size());
        for (int i = 0; i < 25; i++) {
            int expected = 24 - i;
            assertTrue(collected.get(i)[2].contains(String.format("#%04d", expected)),
                    "Row " + i + " got " + collected.get(i)[2]);
        }
    }

    @Test void tailsNewCompleteLinesAndDetectsPartialAndRotation() throws Exception {
        Path base = dir.resolve("ftp-server.log");
        Path b1 = dir.resolve("ftp-server.log.1");
        writeUtf8(b1, logLine(0, "old") + "\n", false);
        writeUtf8(base, "", false);

        ServerLogReader reader = new ServerLogReader(base.toFile(), 256);
        ServerLogReader.PageResult initial = reader.readLatest(10);
        assertEquals(1, initial.rows.size());
        assertTrue(initial.rows.get(0)[2].contains("#0000"));

        // Append complete line 1 and partial line 2 (no newline yet).
        String line2 = logLine(2, "partial");
        writeUtf8(base, logLine(1, "new1") + "\r\n" + line2, true);
        ServerLogReader.TailResult t1 = reader.readNewer(initial.tail);
        assertFalse(t1.rotated);
        assertEquals(1, t1.rows.size());
        assertTrue(t1.rows.get(0)[2].contains("#0001"));

        // Finish line 2 and append line 3.
        writeUtf8(base, "\n" + logLine(3, "new3") + "\n", true);
        ServerLogReader.TailResult t2 = reader.readNewer(t1.tail);
        assertFalse(t2.rotated);
        assertEquals(2, t2.rows.size());
        assertTrue(t2.rows.get(0)[2].contains("#0003"));
        assertTrue(t2.rows.get(1)[2].contains("#0002"));

        // Truncate/rotate with larger completely new content -> fingerprint detects rotation.
        StringBuilder rotated = new StringBuilder();
        for (int i = 100; i < 120; i++) rotated.append(logLine(i, "rotated")).append('\n');
        writeUtf8(base, rotated.toString(), false);
        ServerLogReader.TailResult t3 = reader.readNewer(t2.tail);
        assertTrue(t3.rotated);

        // Stale cursor detection on readOlder after rotation.
        ServerLogReader.PageResult stale = reader.readOlder(initial.cursor, t2.tail, 10);
        assertTrue(stale.stale);
    }

    @Test void readsLongLinesLargerThanChunkSize() throws Exception {
        Path base = dir.resolve("ftp-server.log");
        StringBuilder payload = new StringBuilder();
        for (int i = 0; i < 600; i++) payload.append("长文本");
        String longSuffix = payload.toString();

        StringBuilder content = new StringBuilder();
        content.append(logLine(0, "head")).append('\n');
        content.append(logLine(1, longSuffix)).append('\n');
        content.append(logLine(2, "tail")).append('\n');
        writeUtf8(base, content.toString(), false);

        ServerLogReader reader = new ServerLogReader(base.toFile(), 256);
        ServerLogReader.PageResult p1 = reader.readLatest(2);
        assertEquals(2, p1.rows.size());
        assertTrue(p1.rows.get(0)[2].contains("#0002"));
        assertTrue(p1.rows.get(1)[2].endsWith(longSuffix));
        assertTrue(p1.hasMore);

        ServerLogReader.PageResult p2 = reader.readOlder(p1.cursor, p1.tail, 2);
        assertEquals(1, p2.rows.size());
        assertTrue(p2.rows.get(0)[2].contains("#0000"));
        assertFalse(p2.hasMore);
    }

    @Test void handlesMissingFileAndEmptyFileCleanly() throws Exception {
        File missing = dir.resolve("missing.log").toFile();
        ServerLogReader reader = new ServerLogReader(missing, 256);
        ServerLogReader.PageResult page = reader.readLatest(10);
        assertTrue(page.rows.isEmpty());
        assertFalse(page.hasMore);
        assertFalse(page.stale);

        ServerLogReader.TailResult tail = reader.readNewer(page.tail);
        assertFalse(tail.rotated);
        assertTrue(tail.rows.isEmpty());
    }
}
