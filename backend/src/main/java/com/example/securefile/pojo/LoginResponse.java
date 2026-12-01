package com.example.securefile.pojo;

import lombok.Data;

@Data
public class LoginResponse {
    private String token;
    private String username;
    private Long userId;
    private boolean enclaveEnabled;
    /** 角色：USER / ADMIN，供前端控制管理员专属视图 */
    private String role;
    /** 该用户的存储配额（字节） */
    private Long quotaBytes;

    public LoginResponse(String token, String username, Long userId, boolean enclaveEnabled,
                         String role, Long quotaBytes) {
        this.token = token;
        this.username = username;
        this.userId = userId;
        this.enclaveEnabled = enclaveEnabled;
        this.role = role == null ? "USER" : role;
        this.quotaBytes = quotaBytes;
    }
}
