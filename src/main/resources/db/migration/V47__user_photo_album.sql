CREATE TABLE IF NOT EXISTS user_photo_album (
    id VARCHAR(64) NOT NULL COMMENT '合照记录唯一ID',
    user_id VARCHAR(64) NOT NULL COMMENT '所属用户ID',
    bird_id VARCHAR(64) NOT NULL DEFAULT '' COMMENT '关联小鸟或IP ID',
    style_id VARCHAR(32) NOT NULL DEFAULT 'natural' COMMENT '合照风格标识',
    label VARCHAR(64) NOT NULL DEFAULT '在路上' COMMENT '地点或打卡标签',
    image_url VARCHAR(512) NOT NULL COMMENT 'OSS图片URL（仅存地址不存二进制）',
    created_at_ms BIGINT NOT NULL COMMENT '拍摄时间戳（毫秒）',
    is_deleted TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删 1已删',
    gmt_create DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    gmt_modified DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_user_deleted_created (user_id, is_deleted, created_at_ms DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户合照打卡云端相册表';
