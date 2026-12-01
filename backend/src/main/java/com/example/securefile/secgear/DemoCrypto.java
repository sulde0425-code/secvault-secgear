package com.example.securefile.secgear;

import org.springframework.stereotype.Component;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 本地演示实现：完全用 Java JCE 模拟 Enclave 行为。
 * 密钥由 salt 派生，密文格式 iv:tag:cipher（均为 Base64），与 prod 实现保持相同接口。
 */
@Component
@Profile({"demo", "mysql-demo"})
public class DemoCrypto implements EnclaveCrypto {

    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    @Override
    public boolean isTeeEnabled() {
        return false;
    }

    @Override
    public String generateSealedKey(String salt) {
        try {
            KeyGenerator kg = KeyGenerator.getInstance("AES");
            kg.init(256);
            byte[] key = kg.generateKey().getEncoded();
            // 演示中密封结果就是密钥本身；生产环境这一步由 cc_enclave_seal_data 完成，
            // 密钥明文永不离开 Enclave
            return b64(key);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public String encrypt(String sealedKeyHex, byte[] plaintext) {
        try {
            SecretKeySpec key = new SecretKeySpec(unsealKey(sealedKeyHex), "AES");
            byte[] iv = new byte[IV_LEN];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] out = cipher.doFinal(plaintext);
            byte[] ct = new byte[out.length - 16];
            byte[] tag = new byte[16];
            System.arraycopy(out, 0, ct, 0, ct.length);
            System.arraycopy(out, ct.length, tag, 0, 16);
            return b64(iv) + ":" + b64(tag) + ":" + b64(ct);
        } catch (Exception e) {
            throw new RuntimeException("加密失败", e);
        }
    }

    @Override
    public byte[] decrypt(String sealedKeyHex, String payload) {
        try {
            String[] parts = payload.split(":", 3);
            if (parts.length != 3) throw new IllegalArgumentException("密文格式错误");
            byte[] iv = unb64(parts[0]);
            byte[] tag = unb64(parts[1]);
            byte[] ct = unb64(parts[2]);
            byte[] combined = new byte[ct.length + tag.length];
            System.arraycopy(ct, 0, combined, 0, ct.length);
            System.arraycopy(tag, 0, combined, ct.length, tag.length);

            SecretKeySpec key = new SecretKeySpec(unsealKey(sealedKeyHex), "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return cipher.doFinal(combined);
        } catch (Exception e) {
            throw new RuntimeException("解密失败（密钥错误或密文被篡改）", e);
        }
    }

    private byte[] unsealKey(String sealed) {
        // demo 模式的 sealed_key 存的是密钥本身（Base64）；prod 模式这里是 TEE unseal 的结果
        return unb64(sealed);
    }

    private static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }
    private static byte[] unb64(String s) { return Base64.getDecoder().decode(s); }
}
