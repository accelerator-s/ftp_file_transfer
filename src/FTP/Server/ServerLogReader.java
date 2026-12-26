package FTP.Server;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 倒序分块读取服务端日志文件（支持轮转备份文件 .1/.2/... 以及末尾增量追踪）。
 */
final class ServerLogReader {
    static final int DEFAULT_CHUNK_SIZE = 32 * 1024;
    static final int MAX_LONG_LINE_BYTES = 2 * 1024 * 1024;
    static final int MAX_TAIL_DELTA_BYTES = 1024 * 1024;
    private static final int FINGERPRINT_BYTES = 128;

    private final File baseFile;
    private final int chunkSize;

    ServerLogReader(File baseFile) {
        this(baseFile, DEFAULT_CHUNK_SIZE);
    }

    ServerLogReader(File baseFile, int chunkSize) {
        this.baseFile = baseFile;
        this.chunkSize = Math.max(256, chunkSize);
    }

    static final class TailState {
        final long offset;
        final long lastModified;
        final byte[] fingerprint;

        TailState(long offset, long lastModified, byte[] fingerprint) {
            this.offset = offset;
            this.lastModified = lastModified;
            this.fingerprint = fingerprint;
        }
    }

    static final class Cursor {
        final int fileIndex;
        final long offset;
        final byte[] fileFingerprint;

        Cursor(int fileIndex, long offset, byte[] fileFingerprint) {
            this.fileIndex = fileIndex;
            this.offset = offset;
            this.fileFingerprint = fileFingerprint;
        }
    }

    static final class PageResult {
        final List<String[]> rows;
        final Cursor cursor;
        final TailState tail;
        final boolean hasMore;
        final boolean stale;

        PageResult(List<String[]> rows, Cursor cursor, TailState tail, boolean hasMore, boolean stale) {
            this.rows = rows;
            this.cursor = cursor;
            this.tail = tail;
            this.hasMore = hasMore;
            this.stale = stale;
        }

        static PageResult stale() {
            return new PageResult(Collections.emptyList(), null, null, false, true);
        }
    }

    static final class TailResult {
        final List<String[]> rows;
        final TailState tail;
        final boolean rotated;

        TailResult(List<String[]> rows, TailState tail, boolean rotated) {
            this.rows = rows;
            this.tail = tail;
            this.rotated = rotated;
        }

        static TailResult rotated() {
            return new TailResult(Collections.emptyList(), null, true);
        }

        static TailResult unchanged(TailState tail) {
            return new TailResult(Collections.emptyList(), tail, false);
        }
    }

    File fileAt(int index) {
        if (index <= 0) return baseFile;
        return new File(baseFile.getPath() + "." + index);
    }

    /** 读取最新的一页日志（倒序：最新在前），并初始化末尾追踪状态与向前翻页游标。 */
    PageResult readLatest(int maxEntries) throws IOException {
        TailState tail = snapshotTail();
        Cursor start = new Cursor(0, tail.offset, tail.fingerprint);
        return readOlderInternal(start, tail, maxEntries, false);
    }

    /** 从游标位置继续向前（更早）读取一页日志（倒序：较新在前）。 */
    PageResult readOlder(Cursor cursor, TailState tail, int maxEntries) throws IOException {
        if (cursor == null || tail == null) {
            return PageResult.stale();
        }
        return readOlderInternal(cursor, tail, maxEntries, true);
    }

    /** 增量读取 active 日志文件末尾新增的完整行（倒序：最新在前）。 */
    TailResult readNewer(TailState prev) throws IOException {
        if (prev == null) return TailResult.rotated();
        if (!baseFile.isFile()) {
            if (prev.offset > 0) return TailResult.rotated();
            return TailResult.unchanged(prev);
        }
        long size = baseFile.length();
        long modified = baseFile.lastModified();
        if (size < prev.offset) {
            return TailResult.rotated();
        }
        if (size == prev.offset) {
            if (prev.offset == 0 || modified == prev.lastModified) {
                return TailResult.unchanged(prev);
            }
            try (RandomAccessFile raf = new RandomAccessFile(baseFile, "r")) {
                if (!matchesFingerprint(raf, size, prev.fingerprint)) {
                    return TailResult.rotated();
                }
            }
            return TailResult.unchanged(new TailState(prev.offset, modified, prev.fingerprint));
        }
        // 单次增量过大时直接重载最新页，避免一次性解析大量日志卡顿界面。
        if (size - prev.offset > MAX_TAIL_DELTA_BYTES) {
            return TailResult.rotated();
        }
        try (RandomAccessFile raf = new RandomAccessFile(baseFile, "r")) {
            if (!matchesFingerprint(raf, size, prev.fingerprint)) {
                return TailResult.rotated();
            }
            int deltaLen = (int) (size - prev.offset);
            byte[] buf = new byte[deltaLen];
            raf.seek(prev.offset);
            raf.readFully(buf);
            int lastLf = lastIndexOfByte(buf, (byte) '\n', 0, buf.length);
            if (lastLf < 0) {
                return TailResult.unchanged(prev);
            }
            List<String[]> rows = new ArrayList<>();
            int lineEnd = lastLf;
            while (lineEnd >= 0) {
                int prevLf = lastIndexOfByte(buf, (byte) '\n', 0, lineEnd);
                int lineStart = prevLf >= 0 ? prevLf + 1 : 0;
                int contentEnd = lineEnd;
                if (contentEnd > lineStart && buf[contentEnd - 1] == '\r') contentEnd--;
                if (contentEnd > lineStart) {
                    String line = new String(buf, lineStart, contentEnd - lineStart, StandardCharsets.UTF_8);
                    String[] parsed = parseLine(line);
                    if (parsed != null) rows.add(parsed);
                }
                if (prevLf < 0) break;
                lineEnd = prevLf;
            }
            long newOffset = prev.offset + lastLf + 1;
            byte[] newFp = prev.fingerprint.length < FINGERPRINT_BYTES
                    ? readFingerprint(raf, size)
                    : prev.fingerprint;
            return new TailResult(rows, new TailState(newOffset, modified, newFp), false);
        }
    }

    private TailState snapshotTail() throws IOException {
        if (!baseFile.isFile()) {
            return new TailState(0L, 0L, new byte[0]);
        }
        long modified = baseFile.lastModified();
        try (RandomAccessFile raf = new RandomAccessFile(baseFile, "r")) {
            long size = raf.length();
            long tailOffset = findTailLineEnd(raf, size);
            byte[] fp = readFingerprint(raf, size);
            return new TailState(tailOffset, modified, fp);
        }
    }

    private PageResult readOlderInternal(Cursor cursor, TailState tail, int maxEntries, boolean verifyActive)
            throws IOException {
        if (verifyActive && !isTailUnrotated(tail)) {
            return PageResult.stale();
        }
        List<String[]> rows = new ArrayList<>(Math.max(1, maxEntries));
        int fileIndex = cursor.fileIndex;
        long pos = cursor.offset;
        byte[] fp = cursor.fileFingerprint;
        boolean needVerifyCurrent = verifyActive;

        while (rows.size() < maxEntries) {
            if (pos <= 0L) {
                int nextIndex = fileIndex + 1;
                File nextFile = fileAt(nextIndex);
                if (!nextFile.isFile()) {
                    return new PageResult(rows, new Cursor(fileIndex, 0L, fp), tail, false, false);
                }
                fileIndex = nextIndex;
                pos = nextFile.length();
                fp = null;
                needVerifyCurrent = false;
                if (pos <= 0L) continue;
            }

            File f = fileAt(fileIndex);
            if (!f.isFile()) {
                if (needVerifyCurrent) return PageResult.stale();
                return new PageResult(rows, new Cursor(fileIndex, 0L, new byte[0]), tail, false, false);
            }

            try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
                long size = raf.length();
                if (needVerifyCurrent) {
                    if (size < pos || (fp != null && !matchesFingerprint(raf, size, fp))) {
                        return PageResult.stale();
                    }
                    needVerifyCurrent = false;
                }
                if (fp == null) {
                    fp = readFingerprint(raf, size);
                }
                if (pos > size) {
                    pos = size;
                }
                pos = readBackwardFromFile(raf, pos, maxEntries, rows);
            }
        }

        boolean hasMore = pos > 0L || hasNonEmptyBackupFrom(fileIndex + 1);
        return new PageResult(rows, new Cursor(fileIndex, pos, fp), tail, hasMore, false);
    }

    private boolean isTailUnrotated(TailState tail) throws IOException {
        if (!baseFile.isFile()) {
            return tail.offset == 0L;
        }
        long size = baseFile.length();
        if (size < tail.offset) return false;
        if (tail.fingerprint.length == 0) return true;
        try (RandomAccessFile raf = new RandomAccessFile(baseFile, "r")) {
            return matchesFingerprint(raf, size, tail.fingerprint);
        }
    }

    private boolean hasNonEmptyBackupFrom(int startIndex) {
        for (int idx = startIndex; ; idx++) {
            File next = fileAt(idx);
            if (!next.isFile()) return false;
            if (next.length() > 0L) return true;
        }
    }

    private long readBackwardFromFile(RandomAccessFile raf, long endPos, int maxEntries, List<String[]> rows)
            throws IOException {
        long pos = endPos;
        while (pos > 0L && rows.size() < maxEntries) {
            int window = chunkSize;
            long readStart;
            byte[] buf;
            int sliceStart;
            while (true) {
                readStart = Math.max(0L, pos - window);
                int len = (int) (pos - readStart);
                buf = new byte[len];
                raf.seek(readStart);
                raf.readFully(buf);
                if (readStart == 0L) {
                    sliceStart = 0;
                    break;
                }
                // 跳过起始处可能被截断的半行；UTF-8 中 0x0A 不会出现在多字节字符内部。
                int searchLimit = (buf.length > 0 && buf[buf.length - 1] == '\n') ? buf.length - 1 : buf.length;
                int firstLf = indexOfByte(buf, (byte) '\n', 0, searchLimit);
                if (firstLf >= 0) {
                    sliceStart = firstLf + 1;
                    break;
                }
                if (window >= MAX_LONG_LINE_BYTES) {
                    // 单行异常超长时跳过，避免内存暴涨。
                    pos = readStart;
                    sliceStart = buf.length;
                    break;
                }
                window = Math.min(window * 2, MAX_LONG_LINE_BYTES);
            }
            if (sliceStart >= buf.length) {
                continue;
            }
            int lineEnd = buf.length;
            if (lineEnd > sliceStart && buf[lineEnd - 1] == '\n') lineEnd--;
            long nextPos = readStart + sliceStart;
            while (lineEnd > sliceStart && rows.size() < maxEntries) {
                int prevLf = lastIndexOfByte(buf, (byte) '\n', sliceStart, lineEnd);
                int lineStart = prevLf >= 0 ? prevLf + 1 : sliceStart;
                int contentEnd = lineEnd;
                if (contentEnd > lineStart && buf[contentEnd - 1] == '\r') contentEnd--;
                if (contentEnd > lineStart) {
                    String line = new String(buf, lineStart, contentEnd - lineStart, StandardCharsets.UTF_8);
                    String[] parsed = parseLine(line);
                    if (parsed != null) rows.add(parsed);
                }
                nextPos = readStart + lineStart;
                lineEnd = prevLf >= 0 ? prevLf : sliceStart;
            }
            pos = rows.size() >= maxEntries ? nextPos : (readStart + sliceStart);
        }
        return pos;
    }

    private long findTailLineEnd(RandomAccessFile raf, long size) throws IOException {
        if (size <= 0L) return 0L;
        raf.seek(size - 1);
        if (raf.readByte() == '\n') return size;
        long pos = size;
        while (pos > 0L) {
            long start = Math.max(0L, pos - chunkSize);
            byte[] buf = new byte[(int) (pos - start)];
            raf.seek(start);
            raf.readFully(buf);
            int lf = lastIndexOfByte(buf, (byte) '\n', 0, buf.length);
            if (lf >= 0) return start + lf + 1;
            pos = start;
        }
        return 0L;
    }

    private static byte[] readFingerprint(RandomAccessFile raf, long size) throws IOException {
        int len = (int) Math.min(size, FINGERPRINT_BYTES);
        if (len <= 0) return new byte[0];
        byte[] fp = new byte[len];
        raf.seek(0L);
        raf.readFully(fp);
        return fp;
    }

    private static boolean matchesFingerprint(RandomAccessFile raf, long size, byte[] expected) throws IOException {
        if (expected == null || expected.length == 0) return true;
        if (size < expected.length) return false;
        byte[] actual = new byte[expected.length];
        raf.seek(0L);
        raf.readFully(actual);
        return Arrays.equals(actual, expected);
    }

    private static int indexOfByte(byte[] buf, byte target, int from, int to) {
        for (int i = from; i < to; i++) {
            if (buf[i] == target) return i;
        }
        return -1;
    }

    private static int lastIndexOfByte(byte[] buf, byte target, int from, int to) {
        for (int i = to - 1; i >= from; i--) {
            if (buf[i] == target) return i;
        }
        return -1;
    }

    static String[] parseLine(String line) {
        if (line == null || line.length() < 26 || line.charAt(0) != '[') return null;
        if (line.charAt(20) != ']' || line.charAt(21) != ' ' || line.charAt(22) != '[') return null;
        int end = line.indexOf("] ", 23);
        if (end <= 23) return null;
        return new String[] { line.substring(1, 20), line.substring(23, end), line.substring(end + 2) };
    }
}
