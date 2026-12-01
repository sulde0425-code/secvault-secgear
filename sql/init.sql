-- ============================================================
-- 安全文件存储系统 数据库初始化脚本
-- 目标数据库：MySQL 8.0 / openEuler 上可使用 MariaDB 兼容
-- 库名：securefile
-- 说明：本系统只在数据库中保存「文件元数据」和「被 SecGear 密封的密钥」，
--       文件正文以密文形式存放于磁盘 /data/cipher 目录。
-- ============================================================

CREATE DATABASE IF NOT EXISTS securefile
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_general_ci;

USE securefile;

-- ------------------------------------------------------------
-- 用户表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    username      VARCHAR(64)  NOT NULL COMMENT '登录用户名',
    password_hash VARCHAR(255) NOT NULL COMMENT '密码哈希（BCrypt）',
    salt          VARCHAR(64)  NOT NULL COMMENT '口令派生盐，用于生成用户种子密钥',
    sealed_key    TEXT         NULL     COMMENT '被 Enclave 密封的用户数据密钥（hex），明文永不出 TEE',
    role          VARCHAR(16)  NOT NULL DEFAULT 'USER' COMMENT '角色：USER/ADMIN',
    quota_bytes   BIGINT       NOT NULL DEFAULT 104857600 COMMENT '可存空间上限（字节），默认100MB',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户表';

-- ------------------------------------------------------------
-- 文件元数据表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS file_meta (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '文件ID',
    user_id       BIGINT       NOT NULL COMMENT '所属用户ID',
    original_name VARCHAR(255) NOT NULL COMMENT '原始文件名',
    display_name  VARCHAR(255) NULL     COMMENT '用户自定义显示名（下载时使用）',
    compressed    TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '上传时是否压缩存储',
    cipher_name   VARCHAR(128) NOT NULL COMMENT '磁盘密文文件名（UUID）',
    size          BIGINT       NOT NULL COMMENT '原始文件大小（字节）',
    content_type  VARCHAR(128) NULL     COMMENT 'MIME 类型',
    iv            VARCHAR(64)  NOT NULL COMMENT 'AES-GCM 随机 IV（hex，16字节）',
    tag           VARCHAR(64)  NOT NULL COMMENT 'AES-GCM 认证标签（hex，16字节）',
    sha256        VARCHAR(64)  NULL     COMMENT '明文 SHA-256，用于完整性校验',
    algorithm     VARCHAR(64)  NOT NULL DEFAULT 'AES-256-GCM' COMMENT '加密算法',
    storage_path  VARCHAR(512) NOT NULL COMMENT '密文文件路径',
    upload_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
    PRIMARY KEY (id),
    KEY idx_user_id (user_id),
    KEY idx_upload_time (upload_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='加密文件元数据表';

-- ------------------------------------------------------------
-- 审计日志表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_log (
    id          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '日志ID',
    user_id     BIGINT      NULL COMMENT '操作用户ID',
    username    VARCHAR(64) NULL COMMENT '操作用户名',
    operation   VARCHAR(64) NOT NULL COMMENT '操作类型：UPLOAD/DOWNLOAD/DELETE/LOGIN',
    file_name   VARCHAR(255) NULL COMMENT '文件名',
    detail      VARCHAR(500) NULL COMMENT '详情',
    ip          VARCHAR(64)  NULL COMMENT '来源IP',
    cost_ms     BIGINT       NULL COMMENT '耗时（毫秒）',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
    PRIMARY KEY (id),
    KEY idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作审计日志表';

-- ------------------------------------------------------------
-- 演示账号由应用启动时自动创建（demo / 123456）
-- 说明：SecureFileApplication.initDemoUser 会在 demo 账号不存在时，
--       用与 salt 匹配的正确 BCrypt 哈希写入。此处不要预置哈希，
--       否则启动逻辑认为账号已存在而跳过，导致登录失败。
-- ------------------------------------------------------------
