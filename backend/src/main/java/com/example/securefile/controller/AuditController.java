package com.example.securefile.controller;

import com.example.securefile.common.Result;
import com.example.securefile.config.RequireAdmin;
import com.example.securefile.mapper.AuditLogMapper;
import com.example.securefile.pojo.AuditLog;
import com.example.securefile.secgear.EnclaveCrypto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final AuditLogMapper auditLogMapper;
    private final EnclaveCrypto crypto;

    @Value("${secgear.mode:demo}")
    private String teeMode;

    public AuditController(AuditLogMapper auditLogMapper, EnclaveCrypto crypto) {
        this.auditLogMapper = auditLogMapper;
        this.crypto = crypto;
    }

    @RequireAdmin
    @GetMapping("/recent")
    public Result<?> recent() {
        return Result.ok(auditLogMapper.recent());
    }

    @RequireAdmin
    @GetMapping("/tee-status")
    public Result<?> teeStatus() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", crypto.isTeeEnabled());
        m.put("mode", teeMode);
        m.put("algorithm", "sgx".equals(teeMode) ? "AES-128-GCM" : "AES-256-GCM");
        return Result.ok(m);
    }
}
