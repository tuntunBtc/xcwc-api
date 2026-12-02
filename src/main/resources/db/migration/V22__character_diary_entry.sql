CREATE TABLE character_diary_entry (
  sequence_no BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  id CHAR(32) NOT NULL UNIQUE,
  user_id VARCHAR(32) NOT NULL,
  character_id VARCHAR(32) NOT NULL,
  diary_date DATE NOT NULL,
  request_id VARBINARY(64) NOT NULL,
  kind VARCHAR(16) NOT NULL,
  body VARCHAR(5000) NOT NULL,
  letter_id CHAR(32),
  owner_revision BIGINT,
  created_at TIMESTAMP(6) NOT NULL,
  read_at TIMESTAMP(6) NULL,
  UNIQUE (user_id, character_id, request_id),
  UNIQUE (letter_id),
  FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE
);
CREATE INDEX ix_character_diary_day ON character_diary_entry(user_id, character_id, diary_date, sequence_no);
CREATE INDEX ix_character_diary_unread ON character_diary_entry(user_id, character_id, kind, read_at, diary_date);
