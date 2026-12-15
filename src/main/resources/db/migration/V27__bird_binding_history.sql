CREATE TABLE bird_binding_history (
  id VARCHAR(32) PRIMARY KEY,
  binding_id VARCHAR(32) NOT NULL,
  user_id VARCHAR(32) NOT NULL,
  bird_id VARCHAR(32) NOT NULL,
  nickname VARCHAR(48) NOT NULL,
  adopted_at TIMESTAMP NOT NULL,
  released_at TIMESTAMP NULL,
  adopt_request_id VARCHAR(64) NULL,
  release_request_id VARCHAR(64) NULL,
  restored BOOLEAN NOT NULL DEFAULT FALSE,
  FOREIGN KEY (binding_id) REFERENCES bird_binding(id) ON DELETE CASCADE,
  FOREIGN KEY (user_id) REFERENCES app_user(id),
  FOREIGN KEY (bird_id) REFERENCES bird(id)
);
CREATE INDEX bbh_bird_idx ON bird_binding_history(bird_id, adopted_at);
CREATE INDEX bbh_user_idx ON bird_binding_history(user_id, adopted_at);
CREATE INDEX bbh_user_adopt_req_idx ON bird_binding_history(user_id, adopt_request_id);
CREATE INDEX bbh_user_release_req_idx ON bird_binding_history(user_id, release_request_id);

INSERT INTO bird_binding_history(id, binding_id, user_id, bird_id, nickname, adopted_at, released_at, adopt_request_id, release_request_id, restored)
SELECT id, id, user_id, bird_id, nickname, created_at, released_at, request_id, release_request_id, FALSE
FROM bird_binding;
