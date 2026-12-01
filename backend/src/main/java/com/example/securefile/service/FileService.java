package com.example.securefile.service;

import com.example.securefile.common.BusinessException;
import com.example.securefile.mapper.FileMetaMapper;
import com.example.securefile.mapper.UserMapper;
import com.example.securefile.pojo.FileMeta;
import com.example.securefile.pojo.User;
import com.example.securefile.secgear.EnclaveCrypto;
import com.example.securefile.secgear.ChunkSession;
import com.example.securefile.util.ZipUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

@Service
public class FileService {

    private final FileMetaMapper fileMapper;
    private final UserMapper userMapper;
    private final AuthService authService;
    private final EnclaveCrypto crypto;
    private final Path cipherDir;

    @Value("${secgear.mode:demo}")
    private String teeMode;

    /** 用户未单独设置配额时的默认值（与 init.sql / upgrade_v2.sql 一致） */
    @Value("${app.default-quota-bytes:104857600}")
    private long defaultQuotaBytes;

    @Value("${app.max-upload-bytes:104857600}")
    private long maxUploadBytes;

    public FileService(FileMetaMapper fileMapper, UserMapper userMapper, AuthService authService,
                       EnclaveCrypto crypto, Path cipherDir) {
        this.fileMapper = fileMapper;
        this.userMapper = userMapper;
        this.authService = authService;
        this.crypto = crypto;
        this.cipherDir = cipherDir;
    }

    /** 兼容旧调用：不改名、不压缩 */
    @Transactional
    public FileMeta upload(Long userId, MultipartFile file) {
        return upload(userId, file, null, false);
    }

    /**
     * @param displayName 用户自定义显示名（会做 basename 净化，防路径穿越）
     * @param compress    是否在 REE 侧先压缩，再送入 Enclave 加密
     */
    @Transactional
    public FileMeta upload(Long userId, MultipartFile file, String displayName, boolean compress) {
        if (file.getSize() > maxUploadBytes) throw new BusinessException("文件超过单文件上限");
        if (file.isEmpty()) throw new BusinessException("文件为空");
        User user = userMapper.lockById(userId);
        if (user == null) throw new BusinessException("用户不存在");

        // 配额校验放在加密之前，避免超限时白做一次 TEE 运算
        long quota = user.getQuotaBytes() == null ? defaultQuotaBytes : user.getQuotaBytes();
        long used = fileMapper.sumSizeByUser(userId);
        if (used + file.getSize() > quota) {
            throw new BusinessException("存储空间不足：已用 " + formatSize(used) + " / 配额 "
                    + formatSize(quota) + "，本次文件 " + formatSize(file.getSize())
                    + "，请先删除文件或联系管理员扩容");
        }

        if (user.getSealedKey() == null) {
            user.setSealedKey(crypto.generateSealedKey(user.getSalt()));
            userMapper.updateSealedKey(userId, user.getSealedKey());
        }

        try {
            String original = file.getOriginalFilename() == null ? "unnamed" : file.getOriginalFilename();
            String display = ZipUtil.safeName(
                    (displayName == null || displayName.trim().isEmpty()) ? original : displayName);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String cipherName = UUID.randomUUID().toString().replace("-", "") + ChunkFile.EXTENSION;
            Path target = Files.createFile(cipherDir.resolve(cipherName));
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        try {
                            Files.deleteIfExists(target);
                        } catch (IOException e) {
                            org.slf4j.LoggerFactory.getLogger(FileService.class).warn("Cipher cleanup failed", e);
                        }
                    }
                }
            });
            long encodedSize;
            try (ChunkSession session = crypto.openChunks(user.getSealedKey(), true);
                 DigestInputStream source = new DigestInputStream(file.getInputStream(), digest)) {
                encodedSize = ChunkFile.write(target, session, source, compress ? display : null);
            }

            FileMeta meta = new FileMeta();
            meta.setUserId(userId);
            meta.setOriginalName(original);
            meta.setDisplayName(display);
            meta.setCompressed(compress ? 1 : 0);
            meta.setCipherName(cipherName);
            meta.setSize(file.getSize());
            meta.setContentType(file.getContentType());
            meta.setIv(ChunkFile.FORMAT);
            meta.setTag(Long.toString(encodedSize));
            meta.setSha256(toHex(digest.digest()));
            if ("sgx".equals(teeMode)) {
                meta.setAlgorithm("AES-128-GCM (SecGear SGX Enclave)");
            } else if (crypto.isTeeEnabled()) {
                meta.setAlgorithm("AES-256-GCM (SecGear Enclave)");
            } else {
                meta.setAlgorithm("AES-256-GCM (Demo)");
            }
            meta.setStoragePath(target.toString());
            fileMapper.insert(meta);

            authService.audit("UPLOAD", user,
                    original + " → " + display + (compress ? " [压缩存储]" : "")
                            + " (" + file.getSize() + "B)", null);
            return meta;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("上传失败", e);
        }
    }

    public List<FileMeta> list(Long userId) {
        return fileMapper.listByUser(userId);
    }

    public byte[] download(Long userId, Long fileId) {
        FileMeta meta = fileMapper.findById(fileId, userId);
        if (meta == null) throw new BusinessException("文件不存在或无权限");
        User user = userMapper.findById(userId);
        try {
            byte[] result;
            Path path = cipherDir.resolve(meta.getCipherName());
            if (meta.getCipherName().endsWith(ChunkFile.EXTENSION)) {
                try (ChunkSession session = crypto.openChunks(user.getSealedKey(), false)) {
                    result = ChunkFile.read(path, session, Integer.valueOf(1).equals(meta.getCompressed()),
                            Math.toIntExact(meta.getSize()), Long.parseLong(meta.getTag()));
                }
            } else {
                byte[] cipherBytes = Files.readAllBytes(cipherDir.resolve(meta.getCipherName()));
                String payload = meta.getIv() + ":" + meta.getTag() + ":"
                        + java.util.Base64.getEncoder().encodeToString(cipherBytes);
                byte[] plain = crypto.decrypt(user.getSealedKey(), payload);
                // 压缩存储的文件先解压，再做完整性校验与返回
                result = (meta.getCompressed() != null && meta.getCompressed() == 1)
                        ? ZipUtil.decompress(plain) : plain;

            }

            // 完整性校验（针对原始明文）
            if (meta.getSha256() != null && !meta.getSha256().equals(sha256(result)))
                throw new BusinessException("完整性校验失败：文件可能已被篡改");

            authService.audit("DOWNLOAD", user,
                    (meta.getDisplayName() == null || meta.getDisplayName().isEmpty())
                            ? meta.getOriginalName() : meta.getDisplayName(), null);
            return result;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("下载失败", e);
        }
    }

    public void delete(Long userId, Long fileId) {
        FileMeta meta = fileMapper.findById(fileId, userId);
        if (meta == null) throw new BusinessException("文件不存在或无权限");
        try {
            Files.deleteIfExists(cipherDir.resolve(meta.getCipherName()));
            fileMapper.delete(fileId, userId);
            User user = userMapper.findById(userId);
            authService.audit("DELETE", user, meta.getOriginalName(), null);
        } catch (Exception e) {
            throw new RuntimeException("删除失败", e);
        }
    }

    public Object stats(Long userId) {
        User user = userMapper.findById(userId);
        long used = fileMapper.sumSizeByUser(userId);
        long quota = (user == null || user.getQuotaBytes() == null) ? defaultQuotaBytes : user.getQuotaBytes();
        return new Stats(fileMapper.countByUser(userId), used, quota, Math.max(0, quota - used));
    }

    public static class Stats {
        private final long count;
        private final long totalSize;
        private final long quota;
        private final long remaining;

        public Stats(long count, long totalSize, long quota, long remaining) {
            this.count = count;
            this.totalSize = totalSize;
            this.quota = quota;
            this.remaining = remaining;
        }
        public long getCount() { return count; }
        public long getTotalSize() { return totalSize; }
        public long getQuota() { return quota; }
        public long getRemaining() { return remaining; }
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.0f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static String sha256(byte[] data) throws Exception {
        return toHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }
}
