-- ============================================================
-- SecVault P2 升级脚本（v2 -> v3）：改名 + 压缩标志
-- 目标库：securefile（MySQL 8.0）
-- ------------------------------------------------------------
-- 执行前备份：
--   mysqldump -u root -p --databases securefile > /root/securefile_backup_$(date +%F).sql
-- 执行：
--   mysql -u root -p < /opt/secfile/upgrade_v3.sql
-- 说明：幂等，可重复执行；存量文件 display_name 为空、compressed=0，
--       下载时自动回退到原文件名且不解压，兼容旧数据。
-- ============================================================

CREATE DATABASE IF NOT EXISTS securefile
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_general_ci;
USE securefile;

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

CALL sp_add_col_if_missing('file_meta', 'display_name',
    'display_name VARCHAR(255) NULL COMMENT ''用户自定义显示名（下载时使用）'' AFTER original_name');
CALL sp_add_col_if_missing('file_meta', 'compressed',
    'compressed TINYINT(1) NOT NULL DEFAULT 0 COMMENT ''上传时是否压缩存储'' AFTER display_name');

DROP PROCEDURE IF EXISTS sp_add_col_if_missing;

-- 存量文件：显示名回退到原名（可选，保持显式）
UPDATE file_meta SET display_name = original_name WHERE display_name IS NULL OR display_name = '';

-- 执行结果确认
SELECT COUNT(*) AS total_files,
       SUM(CASE WHEN compressed = 1 THEN 1 ELSE 0 END) AS compressed_files
FROM file_meta;
