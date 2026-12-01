package com.example.securefile.pojo;

import lombok.Data;

@Data
public class User {
    private Long id;
    private String username;
    private String passwordHash;
    private String salt;
    private String sealedKey;
    /** 角色：USER / ADMIN（默认 USER，管理员由初始化或 SQL 授权） */
    private String role;
    /** 可存空间上限（字节），null 时按 app.default-quota-bytes 处理 */
    private Long quotaBytes;
    private String createdAt;
}
