package com.example.securefile.secgear;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** 独立校验 DemoCrypto 的 encrypt -> decrypt 闭环（不依赖 Spring 容器） */
public class CryptoSelftest {
    public static void main(String[] args) {
        DemoCrypto crypto = new DemoCrypto();
        String sealedKey = crypto.generateSealedKey("test-salt");
        String plainText = "机密计算 SecGear 文件加密存储测试\nHello Confidential Computing!";
        byte[] plain = plainText.getBytes(StandardCharsets.UTF_8);

        String payload = crypto.encrypt(sealedKey, plain);
        System.out.println("密封密钥(Base64): " + sealedKey.substring(0, 16) + "...");
        System.out.println("密文载荷格式: " + payload.split(":").length + " 段 (iv:tag:cipher)");
        System.out.println("密文是否泄露明文: " + (payload.contains("SecGear") ? "是(!!)" : "否"));

        byte[] decrypted = crypto.decrypt(sealedKey, payload);
        boolean ok = java.util.Arrays.equals(plain, decrypted);
        System.out.println("解密一致性: " + (ok ? "PASS" : "FAIL"));

        // 篡改检测：改动 cipher 最后一个字符应解密失败
        try {
            String[] p = payload.split(":", 3);
            String tampered = p[0] + ":" + p[1] + ":" + p[2].substring(0, p[2].length() - 1)
                    + (p[2].endsWith("A") ? "B" : "A");
            crypto.decrypt(sealedKey, tampered);
            System.out.println("篡改检测: FAIL (篡改后仍能解密)");
        } catch (Exception e) {
            System.out.println("篡改检测: PASS (tag 校验拒绝篡改密文)");
        }
    }
}
