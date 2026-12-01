package com.example.securefile.service;

import com.example.securefile.common.BusinessException;
import com.example.securefile.mapper.AuditLogMapper;
import com.example.securefile.mapper.UserMapper;
import com.example.securefile.pojo.AuditLog;
import com.example.securefile.pojo.AuthRequest;
import com.example.securefile.pojo.LoginResponse;
import com.example.securefile.pojo.User;
import com.example.securefile.secgear.EnclaveCrypto;
import com.example.securefile.util.JwtUtil;
import com.example.securefile.util.PasswordUtil;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletRequest;
import java.security.SecureRandom;
import java.util.Base64;

@Service
public class AuthService {

    private final UserMapper userMapper;
    private final AuditLogMapper auditLogMapper;
    private final JwtUtil jwtUtil;
    private final EnclaveCrypto crypto;

    public AuthService(UserMapper userMapper, AuditLogMapper auditLogMapper,
                       JwtUtil jwtUtil, EnclaveCrypto crypto) {
        this.userMapper = userMapper;
        this.auditLogMapper = auditLogMapper;
        this.jwtUtil = jwtUtil;
        this.crypto = crypto;
    }

    public LoginResponse register(AuthRequest req) {
        if (req.getUsername() == null || req.getUsername().trim().length() < 2)
            throw new BusinessException("用户名至少 2 个字符");
        if (req.getPassword() == null || req.getPassword().length() < 6)
            throw new BusinessException("密码至少 6 个字符");
        if (userMapper.findByUsername(req.getUsername()) != null)
            throw new BusinessException("用户名已存在");

        byte[] saltBytes = new byte[16];
        new SecureRandom().nextBytes(saltBytes);
        String salt = Base64.getEncoder().encodeToString(saltBytes);

        User user = new User();
        user.setUsername(req.getUsername());
        user.setSalt(salt);
        user.setPasswordHash(PasswordUtil.hash(req.getPassword(), salt));
        user.setRole("USER");  // 新注册用户一律为普通用户
        // 注册即在 Enclave 内生成并密封用户数据密钥
        user.setSealedKey(crypto.generateSealedKey(salt));
        userMapper.insert(user);

        String token = jwtUtil.generate(user.getId(), user.getUsername(), user.getRole());
        return new LoginResponse(token, user.getUsername(), user.getId(), crypto.isTeeEnabled(),
                user.getRole(), user.getQuotaBytes());
    }

    public LoginResponse login(AuthRequest req, HttpServletRequest httpReq) {
        User user = userMapper.findByUsername(req.getUsername());
        if (user == null) throw new BusinessException("用户不存在");
        String hash = PasswordUtil.hash(req.getPassword(), user.getSalt());
        if (!hash.equals(user.getPasswordHash())) throw new BusinessException("密码错误");

        String role = user.getRole() == null ? "USER" : user.getRole();
        String token = jwtUtil.generate(user.getId(), user.getUsername(), role);
        audit("LOGIN", user, "登录成功", getIp(httpReq));
        return new LoginResponse(token, user.getUsername(), user.getId(), crypto.isTeeEnabled(),
                role, user.getQuotaBytes());
    }

    public void audit(String op, User user, String detail, String ip) {
        AuditLog log = new AuditLog();
        log.setUserId(user.getId());
        log.setUsername(user.getUsername());
        log.setOperation(op);
        log.setDetail(detail);
        log.setIp(ip);
        auditLogMapper.insert(log);
    }

    private String getIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        return ip == null ? request.getRemoteAddr() : ip.split(",")[0].trim();
    }
}
