CREATE TABLE app_runtime_config (
  config_key VARCHAR(64) PRIMARY KEY,
  config_value VARCHAR(512) NOT NULL DEFAULT '',
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO app_runtime_config(config_key, config_value) VALUES
  ('shop_enabled', 'false'),
  ('weidian_app_id', ''),
  ('weidian_path', '');

CREATE TABLE analytics_funnel_event (
  id CHAR(32) PRIMARY KEY,
  event_date DATE NOT NULL,
  event_name VARCHAR(48) NOT NULL,
  source VARCHAR(32) NOT NULL DEFAULT 'direct',
  session_hash CHAR(64) NOT NULL,
  user_id VARCHAR(64) NULL,
  character_id VARCHAR(64) NULL,
  meta_json VARCHAR(512) NULL,
  created_at TIMESTAMP NOT NULL
);

CREATE INDEX funnel_date_event_idx ON analytics_funnel_event(event_date, event_name, source);
CREATE INDEX funnel_date_session_idx ON analytics_funnel_event(event_date, session_hash);

CREATE TABLE character_diary_delayed_reply (
  letter_id CHAR(32) PRIMARY KEY,
  user_id VARCHAR(64) NOT NULL,
  character_id CHAR(32) NOT NULL,
  pet_id VARCHAR(64) NOT NULL DEFAULT '',
  diary_date DATE NOT NULL,
  letter_text VARCHAR(600) NOT NULL,
  draft_reply VARCHAR(800) NULL,
  due_at TIMESTAMP NOT NULL,
  delivered_at TIMESTAMP NULL,
  created_at TIMESTAMP NOT NULL
);

CREATE INDEX diary_delayed_reply_due_idx ON character_diary_delayed_reply(delivered_at, due_at);
