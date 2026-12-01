DROP TABLE IF EXISTS file_meta;
DROP TABLE IF EXISTS audit_log;
DROP TABLE IF EXISTS sys_user;

CREATE TABLE sys_user (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    salt          VARCHAR(64)  NOT NULL,
    sealed_key    VARCHAR(2000),
    role          VARCHAR(16)  NOT NULL DEFAULT 'USER',
    quota_bytes   BIGINT       NOT NULL DEFAULT 104857600,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE file_meta (
    id            BIGINT       AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT       NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    display_name  VARCHAR(255),
    compressed    BOOLEAN      NOT NULL DEFAULT FALSE,
    cipher_name   VARCHAR(128) NOT NULL,
    size          BIGINT       NOT NULL,
    content_type  VARCHAR(128),
    iv            VARCHAR(64)  NOT NULL,
    tag           VARCHAR(64)  NOT NULL,
    sha256        VARCHAR(64),
    algorithm     VARCHAR(64)  NOT NULL DEFAULT 'AES-256-GCM',
    storage_path  VARCHAR(512) NOT NULL,
    upload_time   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_user_id ON file_meta(user_id);

CREATE TABLE audit_log (
    id          BIGINT       AUTO_INCREMENT PRIMARY KEY,
    user_id     BIGINT,
    username    VARCHAR(64),
    operation   VARCHAR(64)  NOT NULL,
    file_name   VARCHAR(255),
    detail      VARCHAR(500),
    ip          VARCHAR(64),
    cost_ms     BIGINT,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
