package FTP.Server;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 按 IP 与用户名限制登录失败次数，带容量上限和过期清理。
 */
public class LoginThrottle {
    private static final int MAX_ENTRIES = 10_000;
    private static final long CLEANUP_INTERVAL_MS = 60_000L;

    private final boolean enabled;
    private final int maxAttempts;
    private final long lockoutMillis;
    private final Map<String, Deque<Long>> failuresByIp = new LinkedHashMap<>();
    private final Map<String, Deque<Long>> failuresByUser = new LinkedHashMap<>();
    private long lastCleanupAt;

    public LoginThrottle(int maxAttempts, int lockoutMinutes) {
        this(true, maxAttempts, lockoutMinutes);
    }

    public LoginThrottle(boolean enabled, int maxAttempts, int lockoutMinutes) {
        this.enabled = enabled;
        this.maxAttempts = maxAttempts;
        this.lockoutMillis = lockoutMinutes <= 0 ? 0 : lockoutMinutes * 60L * 1000L;
        this.lastCleanupAt = System.currentTimeMillis();
    }

    public synchronized boolean isBlocked(String ip) {
        return isBlocked(ip, null);
    }

    public synchronized boolean isBlocked(String ip, String username) {
        if (!active()) return false;
        long now = System.currentTimeMillis();
        cleanupIfNeeded(now);
        if (ip != null && isKeyBlocked(failuresByIp, ip, now, maxAttempts)) return true;
        // 针对单账号跨 IP 撞库设置更宽松的阈值（2 倍上限）
        if (username != null && !username.isEmpty()) {
            int userLimit = Math.max(maxAttempts * 2, maxAttempts);
            return isKeyBlocked(failuresByUser, username.toLowerCase(java.util.Locale.ROOT), now, userLimit);
        }
        return false;
    }

    public synchronized void recordFailure(String ip) {
        recordFailure(ip, null);
    }

    public synchronized void recordFailure(String ip, String username) {
        if (!active()) return;
        long now = System.currentTimeMillis();
        cleanupIfNeeded(now);
        if (ip != null) recordKey(failuresByIp, ip, now);
        if (username != null && !username.isEmpty()) {
            recordKey(failuresByUser, username.toLowerCase(java.util.Locale.ROOT), now);
        }
    }

    public synchronized void clear(String ip) {
        clear(ip, null);
    }

    public synchronized void clear(String ip, String username) {
        if (ip != null) failuresByIp.remove(ip);
        if (username != null && !username.isEmpty()) {
            failuresByUser.remove(username.toLowerCase(java.util.Locale.ROOT));
        }
    }

    private boolean active() {
        return enabled && lockoutMillis > 0 && maxAttempts > 0;
    }

    private boolean isKeyBlocked(Map<String, Deque<Long>> map, String key, long now, int limit) {
        Deque<Long> times = map.get(key);
        if (times == null) return false;
        prune(times, now);
        if (times.isEmpty()) {
            map.remove(key);
            return false;
        }
        return times.size() >= limit;
    }

    private void recordKey(Map<String, Deque<Long>> map, String key, long now) {
        Deque<Long> times = map.get(key);
        if (times == null) {
            if (map.size() >= MAX_ENTRIES) {
                evictExpired(map, now);
                if (map.size() >= MAX_ENTRIES) {
                    Iterator<String> it = map.keySet().iterator();
                    if (it.hasNext()) {
                        it.next();
                        it.remove();
                    }
                }
            }
            times = new ArrayDeque<>();
            map.put(key, times);
        }
        prune(times, now);
        times.addLast(now);
    }

    private void prune(Deque<Long> times, long now) {
        while (!times.isEmpty() && now - times.peekFirst() > lockoutMillis) {
            times.removeFirst();
        }
    }

    private void cleanupIfNeeded(long now) {
        if (now - lastCleanupAt < CLEANUP_INTERVAL_MS) return;
        lastCleanupAt = now;
        evictExpired(failuresByIp, now);
        evictExpired(failuresByUser, now);
    }

    private void evictExpired(Map<String, Deque<Long>> map, long now) {
        Iterator<Map.Entry<String, Deque<Long>>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Long> times = it.next().getValue();
            prune(times, now);
            if (times.isEmpty()) it.remove();
        }
    }
}
