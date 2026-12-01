package com.example.securefile.pojo;

import lombok.Data;

/** 管理员用户管理视图：账号信息 + 用量统计 */
@Data
public class AdminUserView {
    private Long id;
    private String username;
    private String role;
    private Long quotaBytes;
    private Long usedBytes;
    private Long fileCount;
    private String createdAt;
}
