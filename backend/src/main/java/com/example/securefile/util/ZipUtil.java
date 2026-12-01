package com.example.securefile.util;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 单文件 ZIP 压缩/解压工具。
 *
 * 安全设计：
 * 1. 解压只在内存中完成，不写文件系统，因此 Zip Slip（../ 路径穿越）天然无效；
 *    同时仍对 entry 名做 basename 净化，避免任何下游误用。
 * 2. 解压后大小硬上限 100MB，并对异常压缩比做二次校验，防御 ZIP 炸弹。
 */
public final class ZipUtil {

    /** 解压后允许的最大明文体积 */
    public static final long MAX_UNCOMPRESSED = 100L * 1024 * 1024;
    /** 压缩比阈值：超过 5000:1 视为可疑炸弹（正常文本不会这么极端） */
    private static final double MAX_RATIO = 5000.0;

    private ZipUtil() {}

    /** 把单个文件压成 ZIP，entry 名使用净化后的显示名 */
    public static byte[] compress(String entryName, byte[] data) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            ZipEntry entry = new ZipEntry(safeName(entryName));
            entry.setTime(System.currentTimeMillis());
            zos.putNextEntry(entry);
            zos.write(data);
            zos.closeEntry();
        }
        return bos.toByteArray();
    }

    /** 解压 ZIP 中的第一个 entry 到内存；坏数据或超限时抛 IOException */
    public static byte[] decompress(byte[] zipBytes) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry = zis.getNextEntry();
            if (entry == null) throw new IOException("压缩内容为空");
            // 只取第一个 entry，且忽略 entry 内的路径（不写磁盘，故无路径穿越风险）
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = zis.read(buf)) > 0) {
                total += n;
                if (total > MAX_UNCOMPRESSED) {
                    throw new IOException("解压后体积超出安全上限（100MB），疑似压缩炸弹");
                }
                bos.write(buf, 0, n);
            }
            zis.closeEntry();
            if (total == 0) throw new IOException("压缩内容为空");

            // 二次校验：极端压缩比同样拒绝
            if (zipBytes.length > 0) {
                double ratio = (double) total / zipBytes.length;
                if (ratio > MAX_RATIO) throw new IOException("压缩比异常，疑似压缩炸弹");
            }
            return bos.toByteArray();
        }
    }

    /**
     * 文件名净化：去掉路径分隔符与控制字符，只保留 basename。
     * 对 "../../evil" 这类输入会得到 "evil"。
     */
    public static String safeName(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "file";
        String s = raw.trim().replace('\\', '/');
        int idx = s.lastIndexOf('/');
        if (idx >= 0) s = s.substring(idx + 1);
        s = s.replaceAll("[\\x00-\\x1f\\x7f]", "").trim();
        if (s.isEmpty() || ".".equals(s) || "..".equals(s)) return "file";
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
