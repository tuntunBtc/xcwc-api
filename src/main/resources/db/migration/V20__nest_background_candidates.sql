CREATE TABLE nest_background_candidates (
    character_id VARCHAR(64) PRIMARY KEY,
    version BIGINT NOT NULL,
    images_json MEDIUMTEXT NOT NULL
);
