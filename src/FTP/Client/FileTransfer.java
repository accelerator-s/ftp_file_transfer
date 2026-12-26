package FTP.Client;

import org.apache.commons.net.ftp.FTPFile;

import java.io.IOException;
import java.util.*;

/** 窗口内的剪贴板和拖放共用一份操作规则。只保存选择时的快照，不占用系统剪贴板。 */
final class FileTransfer {
    final String directory;
    final boolean move;
    private final Map<String, FTPFile> entries = new LinkedHashMap<>();
    private final boolean hasDirectory;
    private final boolean valid;

    FileTransfer(String directory, List<FTPFile> files, boolean move) {
        this.directory = directory;
        this.move = move;
        for (FTPFile file : files) entries.put(file.getName(), file);
        hasDirectory = files.stream().anyMatch(FTPFile::isDirectory);
        valid = !entries.isEmpty() && files.stream().allMatch(f ->
                (f.isFile() || f.isDirectory()) && RemoteFiles.version(f) != null);
    }

    boolean allowed(RemoteFiles session) {
        return valid && session != null && session.permits(move, hasDirectory);
    }

    boolean contains(String path) {
        return path.startsWith(prefix(directory)) && entries.containsKey(path.substring(prefix(directory).length()));
    }

    boolean accepts(String folder) {
        if (move && directory.equals(folder)) return false;
        for (FTPFile file : entries.values()) {
            if (!file.isDirectory()) continue;
            String source = prefix(directory) + file.getName();
            if (folder.equals(source) || folder.startsWith(source + "/")) return false;
        }
        return true;
    }

    private static String prefix(String folder) {
        return folder.endsWith("/") ? folder : folder + "/";
    }

    String staleReason(FTPFile[] current) {
        Map<String, FTPFile> found = byName(current);
        for (FTPFile file : entries.values()) {
            FTPFile now = found.get(file.getName());
            if (now == null) return "“" + file.getName() + "”已被删除、移动或重命名，请重新选择。";
            if (!Objects.equals(RemoteFiles.version(file), RemoteFiles.version(now)))
                return "“" + file.getName() + "”已修改或被替换，请重新选择。";
        }
        return null;
    }

    private static Map<String, FTPFile> byName(FTPFile[] files) {
        Map<String, FTPFile> result = new HashMap<>();
        for (FTPFile file : files) result.put(file.getName(), file);
        return result;
    }

    enum Choice { KEEP_BOTH, REPLACE, SKIP, CANCEL }
    interface Conflict {
        Choice resolve(String name, boolean canReplace);
    }

    /** 整批预检后才开始写入。冲突选择在事件线程上完成。 */
    final class Plan {
        final String folder;
        private final Map<String, FTPFile> targets = new LinkedHashMap<>();
        private final Set<FTPFile> completed = new HashSet<>();
        private Map<String, FTPFile> existing;
        private boolean invalid;
        private String active;

        Plan(String folder) {
            this.folder = folder;
        }

        void check(RemoteFiles session) throws IOException {
            if (!accepts(folder)) throw new IOException("不能将项目放入原位置、自身或自己的子文件夹。");
            FTPFile[] current;
            try {
                session.checkAccess(move, hasDirectory);
                for (FTPFile file : entries.values()) RemoteFiles.validate(file.getName());
                current = session.list(directory);
            } catch (IOException ex) {
                invalid = true;
                throw ex;
            }
            String reason = staleReason(current);
            if (reason != null) {
                invalid = true;
                throw new IOException(reason);
            }
            existing = byName(folder.equals(directory) ? current : session.list(folder));
        }

        boolean choose(Conflict conflict) {
            targets.clear();
            Set<String> used = new HashSet<>(existing.keySet());
            used.addAll(entries.keySet());
            for (FTPFile file : entries.values()) {
                String name = file.getName();
                FTPFile other = existing.get(name);
                if (other != null) {
                    Choice choice = folder.equals(directory) ? Choice.KEEP_BOTH
                            : conflict.resolve(name, file.isFile() && other.isFile());
                    if (choice == Choice.CANCEL) return false;
                    if (choice == Choice.SKIP) continue;
                    if (choice == Choice.KEEP_BOTH) {
                        int dot = ClientGUI.baseNameEnd(name, file.isDirectory());
                        String stem = name.substring(0, dot) + " - 副本", ext = name.substring(dot);
                        int n = 2;
                        name = stem + ext;
                        while (used.contains(name)) name = stem + " (" + n++ + ")" + ext;
                    }
                }
                used.add(name);
                targets.put(name, file);
            }
            return !targets.isEmpty();
        }

        void execute(RemoteFiles session) throws IOException {
            for (Map.Entry<String, FTPFile> item : targets.entrySet()) {
                FTPFile file = item.getValue();
                String name = item.getKey();
                active = file.getName();
                session.transfer(move, prefix(directory) + active, file,
                        prefix(folder) + name, existing.get(name));
                completed.add(file);
            }
        }

        String failure(String reason) {
            String progress = completed.isEmpty() ? "" : "已完成 " + completed.size() + " 项。";
            String item = active == null ? "" : "“" + active + "”";
            return progress + item + (move ? "移动" : "复制") + "失败，" + reason;
        }

        int count() { return completed.size(); }

        void completedFolders(java.util.function.BiConsumer<String, String> changed) {
            targets.forEach((name, file) -> {
                if (file.isDirectory() && completed.contains(file)) changed.accept(file.getName(), name);
            });
        }

        FileTransfer remaining() {
            return invalid ? null : afterDrag(FileTransfer.this);
        }

        FileTransfer afterDrag(FileTransfer clipboard) {
            if (!move || completed.isEmpty() || clipboard == null || !directory.equals(clipboard.directory))
                return clipboard;
            Map<String, FTPFile> left = new LinkedHashMap<>(clipboard.entries);
            for (FTPFile done : completed) left.remove(done.getName());
            return left.isEmpty() ? null : new FileTransfer(directory, new ArrayList<>(left.values()), clipboard.move);
        }
    }
}
