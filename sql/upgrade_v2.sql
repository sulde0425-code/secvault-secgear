-- ============================================================
-- SecVault P0 升级脚本（v1 -> v2）：角色骨架 + 配额字段预留
-- 目标库：securefile（MySQL 8.0）
-- ------------------------------------------------------------
-- 执行前务必备份！
--   mysqldump -u root -p --databases securefile > /root/securefile_backup_$(date +%F).sql
-- 执行：
--   mysql -u root -p < /opt/secfile/upgrade_v2.sql
-- 说明：本脚本幂等，可重复执行；已存在的列会被跳过，不会报错。
-- ============================================================

CREATE DATABASE IF NOT EXISTS securefile
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_general_ci;
USE securefile;

-- MySQL 8 不支持 ADD COLUMN IF NOT EXISTS，用存储过程 + information_schema 实现幂等
DROP PROCEDURE IF EXISTS sp_add_col_if_missing;
DELIMITER $$
CREATE PROCEDURE sp_add_col_if_missing(
    IN p_table VARCHAR(64),
    IN p_column VARCHAR(64),
    IN p_definition VARCHAR(500)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND COLUMN_NAME = p_column
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN ', p_definition);
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;

-- P0 使用 role；quota_bytes 为 P1 预留，一并加列避免二次改表
CALL sp_add_col_if_missing('sys_user', 'role',
    'role VARCHAR(16) NOT NULL DEFAULT ''USER'' COMMENT ''角色：USER/ADMIN''');
CALL sp_add_col_if_missing('sys_user', 'quota_bytes',
    'quota_bytes BIGINT NOT NULL DEFAULT 104857600 COMMENT ''可存空间上限（字节），默认100MB''');

DROP PROCEDURE IF EXISTS sp_add_col_if_missing;

-- 存量账号角色补齐（MySQL 默认值已生效，这里保险处理）
UPDATE sys_user SET role = 'USER' WHERE role IS NULL OR role = '';

-- 演示账号作为管理员；若你希望用其他账号做管理员，把下面的 demo 改成实际用户名
UPDATE sys_user SET role = 'ADMIN' WHERE username = 'demo';

-- 执行结果确认
SELECT id, username, role, quota_bytes FROM sys_user ORDER BY id;
