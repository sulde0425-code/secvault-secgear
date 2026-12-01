package com.example.securefile.secgear;

/**
 * 加解密能力抽象。
 * demo 实现：Java 本地 AES-256-GCM（无需 TEE，便于开发演示）
 * prod 实现：通过 CLI 调用 SecGear Enclave，密钥在 TEE 内 seal/unseal
 */
public interface EnclaveCrypto {

    /** 是否真正启用 TEE */
    boolean isTeeEnabled();

    /** 为指定用户生成一把数据密钥并返回其「密封后」的十六进制串 */
    String generateSealedKey(String salt);

    /** 加密：返回 "iv_b64:tag_b64:cipher_b64"（三段 Base64，与 demo 实现一致） */
    String encrypt(String sealedKeyHex, byte[] plaintext);

    /** 解密：输入 "iv_b64:tag_b64:cipher_b64"，返回明文 */
    byte[] decrypt(String sealedKeyHex, String payload);

    default ChunkSession openChunks(String key, boolean encrypt) throws java.io.IOException {
        return new ChunkSession() {
            @Override
            public String encrypt(byte[] data) {
                return EnclaveCrypto.this.encrypt(key, data);
            }

            @Override
            public byte[] decrypt(String payload) {
                return EnclaveCrypto.this.decrypt(key, payload);
            }
        };
    }
}
