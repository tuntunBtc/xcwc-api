CREATE TABLE IF NOT EXISTS nest_interaction_history (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    character_id VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL,
    actions_json MEDIUMTEXT NOT NULL,
    actor_id BIGINT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_nest_history_char_ver (character_id, version)
);
