package com.example.securefile.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** 简单口令哈希工具（演示用；生产建议 BCrypt） */
public final class PasswordUtil {

    private PasswordUtil() {}

    /** SHA-256(salt + ":" + password)，返回 hex */
    public static String hash(String password, String salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest((salt + ":" + password).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
