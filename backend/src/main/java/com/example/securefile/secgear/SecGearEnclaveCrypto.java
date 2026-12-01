package com.example.securefile.secgear;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/**
 * 生产实现：所有密钥操作与加解密都发生在 SecGear Enclave 内。
 * 与 DemoCrypto 使用完全相同的接口（密文三段均为 Base64），Service 层无需感知差异。
 *
 * CLI 接口约定（与 enclave/host/main.cpp 对应）：
 *   genkey <salt>            -> stdin: 无           ; stdout: sealedKeyHex
 *   encrypt <sealedKeyHex>   -> stdin: 明文 Base64   ; stdout: hex(iv):hex(tag):hex(cipher)
 *   decrypt <sealedKeyHex>   -> stdin: iv:tag:cipher(全 hex) ; stdout: 明文 Base64
 *
 * 关键点：
 *   1. 密文体一律走 stdin，不能当命令行参数——Linux 单参数上限 128KB，
 *      文件稍大就会 "Argument list too long" (error=7)。
 *   2. Enclave C++ 侧输出/输入是 hex，而本工程上层（FileService/DemoCrypto）统一用
 *      Base64，因此在此层做 hex <-> Base64 转换，保持接口一致。
 */
@Component
@Profile({"prod", "sgx"})
public class SecGearEnclaveCrypto implements EnclaveCrypto {

    private final SecGearClient client;

    public SecGearEnclaveCrypto(SecGearClient client) {
        this.client = client;
    }

    @Override
    public boolean isTeeEnabled() {
        return true;
    }

    @Override
    public String generateSealedKey(String salt) {
        List<String> out = client.execute("genkey", salt);
        if (out.isEmpty()) throw new RuntimeException("Enclave 未返回密封密钥");
        return out.get(0).trim();
    }

    @Override
    public String encrypt(String sealedKeyHex, byte[] plaintext) {
        String b64 = Base64.getEncoder().encodeToString(plaintext);
        List<String> out = client.executeWithInput(b64, "encrypt", sealedKeyHex);
        if (out.isEmpty()) throw new RuntimeException("Enclave 加密无返回");
        // CLI 输出 hex(iv):hex(tag):hex(cipher)，转成 Base64 三段返回给 Service
        return hexPayloadToB64Payload(out.get(0).trim());
    }

    @Override
    public byte[] decrypt(String sealedKeyHex, String payload) {
        // Service 传来的是 Base64 三段，先转成 hex 三段供 CLI/Enclave 解析
        String hexPayload = b64PayloadToHexPayload(payload);
        List<String> out = client.executeWithInput(hexPayload, "decrypt", sealedKeyHex);
        if (out.isEmpty()) throw new RuntimeException("Enclave 解密无返回");
        return Base64.getDecoder().decode(out.get(0).trim());
    }

    @Override
    public ChunkSession openChunks(String key, boolean encrypt) throws IOException {
        Process process = client.startStream(encrypt ? "encrypt-stream" : "decrypt-stream", key);
        return new ChunkSession() {
            private final DataInputStream input = new DataInputStream(process.getInputStream());
            private final DataOutputStream output = new DataOutputStream(process.getOutputStream());
            private final java.util.concurrent.ScheduledFuture<?> timeout =
                    StreamTimeout.EXECUTOR.schedule(() -> process.destroyForcibly(),
                            10, java.util.concurrent.TimeUnit.MINUTES);

            private byte[] exchange(byte[] frame, int expected) throws IOException {
                output.writeInt(frame.length);
                output.write(frame);
                output.flush();
                if (input.readInt() != expected) throw new IOException("Invalid SecGear frame");
                byte[] result = new byte[expected];
                input.readFully(result);
                return result;
            }

            @Override
            public String encrypt(byte[] data) throws IOException {
                return hexPayloadToB64Payload(new String(exchange(data, data.length * 2 + 58),
                        StandardCharsets.US_ASCII));
            }

            @Override
            public byte[] decrypt(String payload) throws IOException {
                byte[] frame = b64PayloadToHexPayload(payload).getBytes(StandardCharsets.US_ASCII);
                return exchange(frame, (frame.length - 58) / 2);
            }

            @Override
            public void finish() throws IOException {
                exchange(new byte[0], 0);
                try {
                    if (process.waitFor() != 0) throw new IOException("SecGear stream failed");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("SecGear stream interrupted", e);
                }
            }

            @Override
            public void close() {
                timeout.cancel(false);
                if (process.isAlive()) process.destroyForcibly();
                try { input.close(); } catch (IOException ignored) {}
                try { output.close(); } catch (IOException ignored) {}
            }
        };
    }

    private static final class StreamTimeout {
        private static final java.util.concurrent.ScheduledThreadPoolExecutor EXECUTOR =
                new java.util.concurrent.ScheduledThreadPoolExecutor(1, task -> {
                    Thread thread = new Thread(task, "secgear-stream-timeout");
                    thread.setDaemon(true);
                    return thread;
                });

        static {
            EXECUTOR.setRemoveOnCancelPolicy(true);
        }
    }

    private static String hexPayloadToB64Payload(String hexPayload) {
        String[] p = hexPayload.split(":", 3);
        if (p.length != 3) throw new RuntimeException("Enclave 加密结果格式异常: " + hexPayload);
        return b64(hexToBytes(p[0])) + ":" + b64(hexToBytes(p[1])) + ":" + b64(hexToBytes(p[2]));
    }

    private static String b64PayloadToHexPayload(String b64Payload) {
        String[] p = b64Payload.split(":", 3);
        if (p.length != 3) throw new RuntimeException("密文格式异常");
        return hex(Base64.getDecoder().decode(p[0])) + ":"
             + hex(Base64.getDecoder().decode(p[1])) + ":"
             + hex(Base64.getDecoder().decode(p[2]));
    }

    private static String b64(byte[] b) { return Base64.getEncoder().encodeToString(b); }

    private static String hex(byte[] b) {
        char[] out = new char[b.length * 2];
        final char[] H = "0123456789abcdef".toCharArray();
        for (int i = 0; i < b.length; i++) {
            int v = b[i] & 0xFF;
            out[i * 2] = H[v >>> 4];
            out[i * 2 + 1] = H[v & 0x0F];
        }
        return new String(out);
    }

    private static byte[] hexToBytes(String s) {
        int n = s.length();
        if ((n & 1) != 0) throw new IllegalArgumentException("非法 hex 长度: " + n);
        byte[] out = new byte[n / 2];
        for (int i = 0; i < out.length; i++) {
            int h = Character.digit(s.charAt(i * 2), 16);
            int l = Character.digit(s.charAt(i * 2 + 1), 16);
            if (h < 0 || l < 0) throw new IllegalArgumentException("非法 hex 字符: " + s);
            out[i] = (byte) ((h << 4) | l);
        }
        return out;
    }
}
