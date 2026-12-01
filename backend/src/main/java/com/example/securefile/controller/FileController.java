package com.example.securefile.controller;

import com.example.securefile.common.BusinessException;
import com.example.securefile.common.Result;
import com.example.securefile.pojo.AuditLog;
import com.example.securefile.pojo.FileMeta;
import com.example.securefile.service.FileService;
import com.example.securefile.mapper.AuditLogMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/file")
public class FileController {

    private final FileService fileService;
    private final AuditLogMapper auditLogMapper;

    @Value("${app.max-upload-bytes:104857600}")
    private long maxUploadBytes;

    @Value("${secgear.mode:demo}")
    private String teeMode;

    public FileController(FileService fileService, AuditLogMapper auditLogMapper) {
        this.fileService = fileService;
        this.auditLogMapper = auditLogMapper;
    }

    private Long uid(HttpServletRequest req) {
        return (Long) req.getAttribute("uid");
    }
    private String username(HttpServletRequest req) {
        return (String) req.getAttribute("username");
    }

    /** 前端据此动态展示上传上限，避免前后端各写一份硬编码 */
    @GetMapping("/config")
    public Result<?> config() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("maxUploadBytes", maxUploadBytes);
        m.put("maxUploadLabel", formatSize(maxUploadBytes));
        m.put("teeMode", teeMode);
        m.put("description", "文件按 64 KiB 分块加密");
        return Result.ok(m);
    }

    @PostMapping("/upload")
    public Result<?> upload(@RequestParam("file") MultipartFile file,
                            @RequestParam(value = "displayName", required = false) String displayName,
                            @RequestParam(value = "compress", required = false, defaultValue = "false") boolean compress,
                            HttpServletRequest req) {
        if (file.getSize() > maxUploadBytes) {
            throw new BusinessException("单文件上限 " + formatSize(maxUploadBytes)
                    + "，当前文件 " + formatSize(file.getSize()));
        }
        return Result.ok(fileService.upload(uid(req), file, displayName, compress));
    }

    @GetMapping("/list")
    public Result<?> list(HttpServletRequest req) {
        return Result.ok(fileService.list(uid(req)));
    }

    @GetMapping("/stats")
    public Result<?> stats(HttpServletRequest req) {
        return Result.ok(fileService.stats(uid(req)));
    }

    @GetMapping("/download/{id}")
    public ResponseEntity<ByteArrayResource> download(@PathVariable Long id, HttpServletRequest req) {
        byte[] data = fileService.download(uid(req), id);
        FileMeta meta = fileService.list(uid(req)).stream()
                .filter(f -> f.getId().equals(id)).findFirst().orElse(null);
        String name = "download.bin";
        if (meta != null) {
            name = (meta.getDisplayName() == null || meta.getDisplayName().isEmpty())
                    ? meta.getOriginalName() : meta.getDisplayName();
        }
        String encoded = URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentLength(data.length)
                .body(new ByteArrayResource(data));
    }

    @DeleteMapping("/{id}")
    public Result<?> delete(@PathVariable Long id, HttpServletRequest req) {
        fileService.delete(uid(req), id);
        return Result.ok();
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.0f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
