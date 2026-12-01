package com.example.securefile.controller;

import com.example.securefile.common.Result;
import com.example.securefile.config.RequireAdmin;
import com.example.securefile.pojo.AuthRequest;
import com.example.securefile.service.AuthService;
import com.example.securefile.mapper.AuditLogMapper;
import com.example.securefile.secgear.EnclaveCrypto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AuditLogMapper auditLogMapper;
    private final EnclaveCrypto crypto;

    @Value("${secgear.mode:demo}")
    private String teeMode;

    public AuthController(AuthService authService, AuditLogMapper auditLogMapper, EnclaveCrypto crypto) {
        this.authService = authService;
        this.auditLogMapper = auditLogMapper;
        this.crypto = crypto;
    }

    @PostMapping("/register")
    public Result<?> register(@RequestBody AuthRequest req) {
        return Result.ok(authService.register(req));
    }

    @PostMapping("/login")
    public Result<?> login(@RequestBody AuthRequest req, HttpServletRequest request) {
        return Result.ok(authService.login(req, request));
    }

    @RequireAdmin
    @GetMapping("/tee-status")
    public Result<?> teeStatus() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", crypto.isTeeEnabled());
        m.put("mode", teeMode);
        m.put("algorithm", "sgx".equals(teeMode) ? "AES-128-GCM" : "AES-256-GCM");
        m.put("description", teeDescription());
        return Result.ok(m);
    }

    private String teeDescription() {
        if ("sgx".equals(teeMode)) return "SecGear Enclave（Intel SGX 模拟模式）";
        if ("prod".equals(teeMode)) return "SecGear Enclave（iTrustee / SGX 硬件）";
        return "本地演示加密（Java AES-GCM）";
    }
}
