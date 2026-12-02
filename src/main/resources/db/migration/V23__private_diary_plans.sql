ALTER TABLE character_diary_entry ADD COLUMN pet_id VARCHAR(32) NOT NULL DEFAULT '';
CREATE INDEX ix_diary_book_day ON character_diary_entry(user_id,character_id,pet_id,diary_date,sequence_no);
CREATE INDEX ix_diary_book_unread ON character_diary_entry(user_id,character_id,pet_id,kind,read_at,diary_date);

CREATE TABLE character_diary_analysis (
  id CHAR(32) PRIMARY KEY,
  user_id VARCHAR(32) NOT NULL,
  character_id VARCHAR(32) NOT NULL,
  pet_id VARCHAR(32) NOT NULL,
  source_date DATE NOT NULL,
  owner_revision BIGINT NOT NULL,
  pending BOOLEAN NOT NULL,
  UNIQUE(user_id,character_id,pet_id,source_date),
  FOREIGN KEY(user_id) REFERENCES app_user(id) ON DELETE CASCADE
);
CREATE INDEX ix_diary_analysis_pending ON character_diary_analysis(user_id,character_id,pet_id,pending,source_date);

CREATE TABLE character_diary_plan (
  id CHAR(32) PRIMARY KEY,
  origin_id CHAR(32) NOT NULL,
  signature CHAR(64) NOT NULL,
  enabled BOOLEAN NOT NULL,
  base_date DATE NOT NULL,
  base_description VARCHAR(120) NOT NULL,
  base_timing VARCHAR(4) NOT NULL,
  event_date DATE NOT NULL,
  description VARCHAR(120) NOT NULL,
  timing VARCHAR(4) NOT NULL,
  due_at DATETIME(6),
  state VARCHAR(8) NOT NULL,
  UNIQUE(origin_id,signature),
  FOREIGN KEY(origin_id) REFERENCES character_diary_analysis(id) ON DELETE CASCADE
);
CREATE INDEX ix_diary_plan_due ON character_diary_plan(state,due_at,id);

CREATE TABLE character_diary_plan_change (
  plan_id CHAR(32) NOT NULL,
  analysis_id CHAR(32) NOT NULL,
  action_code VARCHAR(12) NOT NULL,
  event_date DATE,
  description VARCHAR(120),
  timing VARCHAR(4),
  PRIMARY KEY(plan_id,analysis_id),
  FOREIGN KEY(plan_id) REFERENCES character_diary_plan(id) ON DELETE CASCADE,
  FOREIGN KEY(analysis_id) REFERENCES character_diary_analysis(id) ON DELETE CASCADE
);
CREATE INDEX ix_diary_plan_change_source ON character_diary_plan_change(analysis_id,plan_id);

CREATE TABLE character_diary_plan_hold (
  plan_id CHAR(32) NOT NULL,
  analysis_id CHAR(32) NOT NULL,
  PRIMARY KEY(plan_id,analysis_id),
  FOREIGN KEY(plan_id) REFERENCES character_diary_plan(id) ON DELETE CASCADE,
  FOREIGN KEY(analysis_id) REFERENCES character_diary_analysis(id) ON DELETE CASCADE
);
CREATE INDEX ix_diary_plan_hold_source ON character_diary_plan_hold(analysis_id,plan_id);
