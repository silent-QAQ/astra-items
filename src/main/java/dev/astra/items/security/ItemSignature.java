package dev.astra.items.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** 生成物品实例序列号与指纹，用于检测外部克隆/篡改。 */
public final class ItemSignature {
    private ItemSignature() {
    }

    public static String newSerial() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static String sign(String secret, long aid, String key, long expireAt, UUID owner, String serial) {
        String raw = (secret == null ? "" : secret) + "|" + aid + "|" + (key == null ? "" : key)
                + "|" + expireAt + "|" + (owner == null ? "" : owner) + "|" + (serial == null ? "" : serial);
        return sha256(raw).substring(0, 24);
    }

    public static boolean verify(String secret, long aid, String key, long expireAt, UUID owner,
                                 String serial, String sign) {
        if (serial == null || serial.isBlank() || sign == null || sign.isBlank()) {
            return false;
        }
        return sign.equals(sign(secret, aid, key, expireAt, owner, serial));
    }

    public static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                out.append(Character.forDigit((value >> 4) & 0xF, 16));
                out.append(Character.forDigit(value & 0xF, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 不可用", error);
        }
    }
}
