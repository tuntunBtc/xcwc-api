-- Unify nest interaction workspace into the primary database and record OSS object_key (YYYY/MM/filename) for new uploads.
ALTER TABLE public_operational_upload ADD COLUMN object_key VARCHAR(128) NULL;

CREATE TABLE IF NOT EXISTS nest_interaction_workspace (
    character_id VARCHAR(64) NOT NULL PRIMARY KEY,
    draft_version BIGINT NOT NULL,
    published_version BIGINT NOT NULL DEFAULT 0,
    draft_json MEDIUMTEXT NOT NULL,
    published_json MEDIUMTEXT
);
