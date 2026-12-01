package com.example.securefile.pojo;

import lombok.Data;

@Data
public class AuditLog {
    private Long id;
    private Long userId;
    private String username;
    private String operation;
    private String fileName;
    private String detail;
    private String ip;
    private Long costMs;
    private String createdAt;
}
