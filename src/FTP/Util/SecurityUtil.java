package FTP.Util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 安全相关的通用辅助方法：日志净化、权限收敛、TLS 过滤、IP 规则与密码校验。 */
public final class SecurityUtil {
    private static final Set<String> FORBIDDEN_PROTOCOLS = new LinkedHashSet<>(Arrays.asList(
            "SSLV2HELLO", "SSLV3", "TLSV1", "TLSV1.0", "TLSV1.1"
    ));

    private static final String[] WEAK_CIPHER_TOKENS = {
            "_NULL_", "_EXPORT_", "_ANON_", "_RC4_", "_RC2_", "_DES_", "3DES",
            "_DES40_", "_MD5", "_DSS_", "_IDEA_", "_SEED_", "_SRP_", "_KRB5_", "TLS_EMPTY_"
    };

    private static final Set<PosixFilePermission> OWNER_FILE = PosixFilePermissions.fromString("rw-------");
    private static final Set<PosixFilePermission> OWNER_DIR = PosixFilePermissions.fromString("rwx------");

    private SecurityUtil() {}

    /** 去除换行与控制字符，防止 CRLF 响应注入或日志伪造。 */
    public static String sanitizeSingleLine(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r' || c == '\n' || c == '\t' || c < 0x20 || c == 0x7f) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 在支持 POSIX 权限的系统上将文件或目录权限收敛为仅属主可访问。 */
    public static void restrictToOwner(Path path, boolean isDirectory) {
        if (path == null) return;
        try {
            if (Files.exists(path)) {
                Files.setPosixFilePermissions(path, isDirectory ? OWNER_DIR : OWNER_FILE);
            }
        } catch (UnsupportedOperationException | IOException | SecurityException ignored) {
            // Windows 或不支持 POSIX 权限的文件系统忽略此操作
        }
    }

    /** 解析并过滤 TLS 协议版本，始终禁用 SSLv3 / TLS 1.0 / TLS 1.1。 */
    public static String[] filterTlsProtocols(String[] supported, String configuredCsv) {
        Set<String> supportedSet = new LinkedHashSet<>();
        if (supported != null) {
            for (String p : supported) supportedSet.add(p);
        }
        List<String> requested = new ArrayList<>();
        if (configuredCsv != null && !configuredCsv.trim().isEmpty()) {
            for (String part : configuredCsv.split(",")) {
                String p = part.trim();
                if (!p.isEmpty()) requested.add(p);
            }
        } else {
            requested.add("TLSv1.3");
            requested.add("TLSv1.2");
        }
        List<String> enabled = new ArrayList<>();
        for (String req : requested) {
            if (FORBIDDEN_PROTOCOLS.contains(req.toUpperCase(Locale.ROOT))) continue;
            for (String sup : supportedSet) {
                if (sup.equalsIgnoreCase(req) && !enabled.contains(sup)) {
                    enabled.add(sup);
                }
            }
        }
        if (enabled.isEmpty()) {
            throw new IllegalStateException("当前 JVM 不支持安全的 TLS 协议（至少需要 TLSv1.2）。");
        }
        return enabled.toArray(new String[0]);
    }

    /** 过滤弱加密套件，仅保留现代安全套件。 */
    public static String[] filterCipherSuites(String[] supported) {
        List<String> strong = new ArrayList<>();
        if (supported != null) {
            for (String cipher : supported) {
                String upper = cipher.toUpperCase(Locale.ROOT);
                boolean weak = false;
                for (String token : WEAK_CIPHER_TOKENS) {
                    if (upper.contains(token)) {
                        weak = true;
                        break;
                    }
                }
                if (weak) continue;
                // 排除旧版 CBC + SHA1 套件，优先 AEAD (GCM/CHACHA20) 及 SHA256/SHA384
                if (upper.endsWith("_SHA")) continue;
                strong.add(cipher);
            }
        }
        if (strong.isEmpty()) {
            throw new IllegalStateException("当前 JVM 未找到可用的安全 TLS 加密套件。");
        }
        return strong.toArray(new String[0]);
    }

    /** 归一化 IPv4-mapped IPv6 地址后比较两个地址是否指向同一主机。 */
    public static boolean sameHost(InetAddress a, InetAddress b) {
        if (a == null || b == null) return false;
        return Arrays.equals(normalizeBytes(a), normalizeBytes(b));
    }

    private static byte[] normalizeBytes(InetAddress addr) {
        byte[] bytes = addr.getAddress();
        if (bytes.length == 16) {
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    mapped = false;
                    break;
                }
            }
            if (mapped && bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff) {
                return Arrays.copyOfRange(bytes, 12, 16);
            }
        }
        return bytes;
    }

    /** 校验 IP 或 CIDR 列表格式，有效时返回 null，否则返回错误说明。 */
    public static String validateIpList(String csv) {
        if (csv == null || csv.trim().isEmpty()) return null;
        for (String raw : csv.split(",")) {
            String entry = raw.trim();
            if (entry.isEmpty()) continue;
            if (!isValidIpOrCidr(entry)) {
                return "无效的 IP 或网段：" + entry;
            }
        }
        return null;
    }

    private static boolean isValidIpOrCidr(String entry) {
        int slash = entry.indexOf('/');
        String ipPart = slash >= 0 ? entry.substring(0, slash).trim() : entry;
        if (!isLiteralIp(ipPart)) return false;
        if (slash < 0) return true;
        String prefixPart = entry.substring(slash + 1).trim();
        try {
            int prefix = Integer.parseInt(prefixPart);
            byte[] addr = InetAddress.getByName(ipPart).getAddress();
            int maxBits = addr.length * 8;
            return prefix >= 0 && prefix <= maxBits;
        } catch (Exception e) {
            return false;
        }
    }

    /** 仅接受字面量 IPv4/IPv6 地址，避免触发 DNS 解析。 */
    public static boolean isLiteralIp(String text) {
        if (text == null || text.trim().isEmpty()) return false;
        String s = text.trim();
        if (s.contains(":")) {
            try {
                return InetAddress.getByName(s).getAddress().length == 16;
            } catch (UnknownHostException e) {
                return false;
            }
        }
        String[] parts = s.split("\\.", -1);
        if (parts.length != 4) return false;
        for (String part : parts) {
            if (!part.matches("[0-9]{1,3}")) return false;
            int n = Integer.parseInt(part);
            if (n < 0 || n > 255) return false;
        }
        return true;
    }

    /** 判断 IP 是否被允许访问（先检查黑名单，再检查非空白名单）。 */
    public static boolean isIpAllowed(String clientIp, String allowCsv, String blockCsv) {
        InetAddress addr;
        try {
            addr = InetAddress.getByName(clientIp);
        } catch (UnknownHostException e) {
            return false;
        }
        if (matchesList(addr, blockCsv)) return false;
        if (allowCsv != null && !allowCsv.trim().isEmpty()) {
            return matchesList(addr, allowCsv);
        }
        return true;
    }

    private static boolean matchesList(InetAddress target, String csv) {
        if (csv == null || csv.trim().isEmpty()) return false;
        byte[] targetBytes = normalizeBytes(target);
        for (String raw : csv.split(",")) {
            String entry = raw.trim();
            if (entry.isEmpty()) continue;
            if (matchesEntry(targetBytes, entry)) return true;
        }
        return false;
    }

    private static boolean matchesEntry(byte[] targetBytes, String entry) {
        int slash = entry.indexOf('/');
        String ipPart = slash >= 0 ? entry.substring(0, slash).trim() : entry;
        if (!isLiteralIp(ipPart)) return false;
        try {
            byte[] netBytes = normalizeBytes(InetAddress.getByName(ipPart));
            if (netBytes.length != targetBytes.length) return false;
            int prefix = slash >= 0 ? Integer.parseInt(entry.substring(slash + 1).trim()) : netBytes.length * 8;
            if (prefix < 0 || prefix > netBytes.length * 8) return false;
            int fullBytes = prefix / 8;
            int remBits = prefix % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (targetBytes[i] != netBytes[i]) return false;
            }
            if (remBits > 0) {
                int mask = (0xff << (8 - remBits)) & 0xff;
                if ((targetBytes[fullBytes] & mask) != (netBytes[fullBytes] & mask)) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 校验密码强度策略，合格时返回 null，否则返回原因。 */
    public static String validatePassword(String username, String password) {
        if (password == null || password.length() < 8) {
            return "密码长度至少需要 8 个字符。";
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return "密码 UTF-8 编码长度不能超过 72 字节。";
        }
        if (username != null && !username.trim().isEmpty()
                && password.equalsIgnoreCase(username.trim())) {
            return "密码不能与用户名相同。";
        }
        boolean hasLower = false, hasUpper = false, hasDigit = false, hasSymbol = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (c >= 'a' && c <= 'z') hasLower = true;
            else if (c >= 'A' && c <= 'Z') hasUpper = true;
            else if (c >= '0' && c <= '9') hasDigit = true;
            else hasSymbol = true;
        }
        int classes = (hasLower ? 1 : 0) + (hasUpper ? 1 : 0) + (hasDigit ? 1 : 0) + (hasSymbol ? 1 : 0);
        if (classes < 2) {
            return "密码需至少包含大写字母、小写字母、数字、符号中的两类。";
        }
        return null;
    }

    /** 校验用户名格式是否合法。 */
    public static boolean isValidUsername(String username) {
        if (username == null) return false;
        String u = username.trim();
        if (u.isEmpty() || u.length() > 64) return false;
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c == ':' || c < 0x20 || c == 0x7f) return false;
        }
        return true;
    }

    /** 判断路径及根节点以内的各级目录是否包含符号链接。 */
    public static boolean containsSymlink(Path root, Path target) {
        Path normRoot = root.toAbsolutePath().normalize();
        Path cur = target.toAbsolutePath().normalize();
        while (cur != null && cur.startsWith(normRoot)) {
            if (Files.isSymbolicLink(cur)) return true;
            if (cur.equals(normRoot)) break;
            cur = cur.getParent();
        }
        return false;
    }

    /** 规范化 FTP 连接地址并校验是否为有效 IPv4（供 PASV 227 响应使用）。 */
    public static boolean isValidIpv4(String ip) {
        if (ip == null || ip.trim().isEmpty()) return false;
        String[] parts = ip.trim().split("\\.", -1);
        if (parts.length != 4) return false;
        for (String part : parts) {
            if (!part.matches("[0-9]{1,3}")) return false;
            int n = Integer.parseInt(part);
            if (n < 0 || n > 255) return false;
        }
        return true;
    }
}
