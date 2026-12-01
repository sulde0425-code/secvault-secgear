package com.example.securefile.controller;

import com.example.securefile.common.BusinessException;
import com.example.securefile.common.Result;
import com.example.securefile.config.RequireAdmin;
import com.example.securefile.mapper.UserMapper;
import com.example.securefile.pojo.AdminUserView;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 管理员接口：用户列表与配额管理（全部标注 @RequireAdmin，由拦截器统一鉴权） */
@RestController
@RequestMapping("/api/admin")
@RequireAdmin
public class AdminController {

    private final UserMapper userMapper;

    public AdminController(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    /** 用户列表 + 用量统计 */
    @GetMapping("/users")
    public Result<?> users() {
        return Result.ok(userMapper.listWithUsage());
    }

    /** 调整用户配额（单位：字节） */
    @PutMapping("/users/{id}/quota")
    public Result<?> updateQuota(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Object raw = body.get("quotaBytes");
        if (raw == null) throw new BusinessException("缺少参数 quotaBytes");
        long quota;
        try {
            quota = ((Number) raw).longValue();
        } catch (ClassCastException e) {
            throw new BusinessException("quotaBytes 必须是数字");
        }
        if (quota < 0) throw new BusinessException("配额不能为负数");
        if (userMapper.findById(id) == null) throw new BusinessException("用户不存在");
        userMapper.updateQuota(id, quota);
        return Result.ok();
    }
}
