package com.example.securefile.pojo;

import lombok.Data;

@Data
public class FileMeta {
    private Long id;
    private Long userId;
    private String originalName;
    /** 用户自定义显示名，下载时优先使用；为空时回退到 originalName */
    private String displayName;
    /** 是否压缩存储：1=上传前已压缩，下载需解压 */
    private Integer compressed;
    private String cipherName;
    private Long size;
    private String contentType;
    private String iv;
    private String tag;
    private String sha256;
    private String algorithm;
    private String storagePath;
    private String uploadTime;
}
