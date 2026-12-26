package FTP.Client;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Set;

/**
 * 客户端密码本地加密存储工具（AES-GCM + PBKDF2WithHmacSHA256）。
 * 每位用户独立生成随机密钥并限制文件权限为仅当前用户可读写。
 */
final class PasswordVault {
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_BYTES = 32;
    private static final int PBKDF2_ITERATIONS = 10000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "v1:";

    private PasswordVault() {}

    static String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) return "";
        try {
            SecretKey key = loadOrCreateKey();
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plainBytes = plaintext.getBytes(StandardCharsets.UTF_8);
            byte[] cipherBytes = cipher.doFinal(plainBytes);
            Arrays.fill(plainBytes, (byte) 0);
            byte[] combined = new byte[iv.length + cipherBytes.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherBytes, 0, combined, iv.length, cipherBytes.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception ignored) {
            return "";
        }
    }

    static String decrypt(String encoded) {
        if (encoded == null || encoded.isEmpty() || !encoded.startsWith(PREFIX)) return "";
        try {
            Path keyPath = keyFilePath();
            if (!Files.isRegularFile(keyPath)) return "";
            SecretKey key = deriveKey(Files.readAllBytes(keyPath));
            byte[] combined = Base64.getDecoder().decode(encoded.substring(PREFIX.length()));
            if (combined.length <= IV_BYTES + TAG_BITS / 8) return "";
            byte[] iv = Arrays.copyOfRange(combined, 0, IV_BYTES);
            byte[] cipherBytes = Arrays.copyOfRange(combined, IV_BYTES, combined.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plainBytes = cipher.doFinal(cipherBytes);
            String result = new String(plainBytes, StandardCharsets.UTF_8);
            Arrays.fill(plainBytes, (byte) 0);
            return result;
        } catch (Exception ignored) {
            return "";
        }
    }

    private static Path keyFilePath() {
        String home = System.getProperty("user.home", ".");
        return Paths.get(home, ".ftp_file_transfer", "client.key");
    }

    private static synchronized SecretKey loadOrCreateKey() throws Exception {
        Path keyPath = keyFilePath();
        byte[] raw;
        if (Files.isRegularFile(keyPath)) {
            raw = Files.readAllBytes(keyPath);
            if (raw.length < KEY_BYTES) {
                raw = generateAndStore(keyPath);
            }
        } else {
            raw = generateAndStore(keyPath);
        }
        try {
            return deriveKey(raw);
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }

    private static byte[] generateAndStore(Path keyPath) throws IOException {
        Path dir = keyPath.getParent();
        if (dir != null) {
            Files.createDirectories(dir);
            restrictDir(dir);
        }
        byte[] raw = new byte[KEY_BYTES];
        RANDOM.nextBytes(raw);
        Files.write(keyPath, raw, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        restrictFile(keyPath);
        return raw;
    }

    private static SecretKey deriveKey(byte[] rawKey) throws Exception {
        int keyBits = Cipher.getMaxAllowedKeyLength("AES") >= 256 ? 256 : 128;
        char[] password = Base64.getEncoder().encodeToString(rawKey).toCharArray();
        byte[] salt = ("ftp-client-vault:" + System.getProperty("user.name", "user")).getBytes(StandardCharsets.UTF_8);
        PBEKeySpec spec = new PBEKeySpec(password, salt, PBKDF2_ITERATIONS, keyBits);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] derived = factory.generateSecret(spec).getEncoded();
            try {
                return new SecretKeySpec(derived, "AES");
            } finally {
                Arrays.fill(derived, (byte) 0);
            }
        } finally {
            spec.clearPassword();
            Arrays.fill(password, '\0');
        }
    }

    private static void restrictDir(Path dir) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE);
            Files.setPosixFilePermissions(dir, perms);
        } catch (Exception ignored) {}
    }

    private static void restrictFile(Path file) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(file, perms);
        } catch (Exception ignored) {}
    }
}
