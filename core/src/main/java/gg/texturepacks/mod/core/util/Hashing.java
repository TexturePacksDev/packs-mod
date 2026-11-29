package gg.texturepacks.mod.core.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** SHA hashing helpers (never call on the render thread for files). */
public final class Hashing {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private Hashing() {
    }

    public static MessageDigest sha256() {
        return digest("SHA-256");
    }

    public static String sha1Hex(String text) {
        MessageDigest d = digest("SHA-1");
        return hex(d.digest(text.getBytes(Json.UTF8)));
    }

    /**
     * Minecraft's server id digest: SHA-1 of the UTF-8 text read as a signed two's complement
     * number in hex, as {@code new BigInteger(sha1).toString(16)} writes it (a leading minus for
     * negative values, no leading zeros). This is the form vanilla servers pass to Mojang's join.
     */
    public static String minecraftDigest(String text) {
        byte[] sha1 = digest("SHA-1").digest(text.getBytes(Json.UTF8));
        return new java.math.BigInteger(sha1).toString(16);
    }

    public static String sha256Hex(byte[] data) {
        return hex(sha256().digest(data));
    }

    public static String sha256Hex(File file) throws IOException {
        MessageDigest d = sha256();
        InputStream in = new FileInputStream(file);
        try {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) d.update(buffer, 0, n);
        } finally {
            in.close();
        }
        return hex(d.digest());
    }

    public static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = HEX[(bytes[i] >> 4) & 0xF];
            out[i * 2 + 1] = HEX[bytes[i] & 0xF];
        }
        return new String(out);
    }

    private static MessageDigest digest(String name) {
        try {
            return MessageDigest.getInstance(name);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(name + " missing", e);
        }
    }
}
