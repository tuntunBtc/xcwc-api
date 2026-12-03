CREATE TABLE character_diary_companion_state (
  id INT PRIMARY KEY,
  enabled_at TIMESTAMP(6) NULL,
  binding_cursor VARCHAR(32) NOT NULL,
  entry_cursor BIGINT NOT NULL
);
INSERT INTO character_diary_companion_state(id,enabled_at,binding_cursor,entry_cursor) VALUES(1,NULL,'',0);

CREATE TABLE character_diary_companion (
  user_id VARCHAR(32) NOT NULL,
  character_id VARCHAR(32) NOT NULL,
  pet_id VARCHAR(32) NOT NULL,
  next_due_at TIMESTAMP(6) NOT NULL,
  last_sent_at TIMESTAMP(6) NULL,
  retry_after TIMESTAMP(6) NULL,
  PRIMARY KEY(user_id,character_id,pet_id),
  FOREIGN KEY(user_id) REFERENCES app_user(id) ON DELETE CASCADE
);
CREATE INDEX ix_diary_companion_due ON character_diary_companion(next_due_at,user_id,character_id,pet_id);
CREATE INDEX ix_diary_book_recent_writing ON character_diary_entry(user_id,character_id,pet_id,kind,created_at);
