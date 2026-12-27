CREATE TABLE IF NOT EXISTS bird_managed_image (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    image_key VARCHAR(64) NOT NULL,
    image_key_lower VARCHAR(64) NOT NULL,
    name VARCHAR(100) NOT NULL,
    category VARCHAR(40) NOT NULL DEFAULT '',
    asset_id VARCHAR(32) NOT NULL,
    remark VARCHAR(500) NOT NULL DEFAULT '',
    mime VARCHAR(64) NOT NULL DEFAULT '',
    width INT NOT NULL DEFAULT 0,
    height INT NOT NULL DEFAULT 0,
    size_bytes BIGINT NOT NULL DEFAULT 0,
    original_name VARCHAR(255) NOT NULL DEFAULT '',
    deleted_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_bird_managed_image_key (image_key_lower, deleted_at),
    INDEX idx_bird_managed_image_created (deleted_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
