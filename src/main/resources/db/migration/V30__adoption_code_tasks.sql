CREATE TABLE adoption_code_task (
  id VARCHAR(32) PRIMARY KEY,
  task_name VARCHAR(80) NOT NULL,
  batch_no VARCHAR(48) NOT NULL UNIQUE,
  character_id VARCHAR(64) NOT NULL,
  brand_name VARCHAR(80) NOT NULL,
  ip_code VARCHAR(8) NOT NULL,
  code_city VARCHAR(12) NOT NULL,
  city_name VARCHAR(48) NOT NULL,
  total_count INT NOT NULL,
  initial_active BOOLEAN NOT NULL DEFAULT TRUE,
  remark VARCHAR(500) NOT NULL DEFAULT '',
  created_by BIGINT NULL,
  created_by_name VARCHAR(64) NOT NULL DEFAULT '',
  export_count INT NOT NULL DEFAULT 0,
  last_exported_at TIMESTAMP NULL,
  created_at TIMESTAMP NOT NULL,
  updated_at TIMESTAMP NOT NULL
);

CREATE INDEX adoption_task_created_idx ON adoption_code_task(created_at);
CREATE INDEX adoption_task_character_idx ON adoption_code_task(character_id);

ALTER TABLE bird ADD COLUMN task_id VARCHAR(32) NULL;
CREATE INDEX bird_task_idx ON bird(task_id);

INSERT INTO sys_menu(menu_name,parent_id,order_num,path,menu_type,visible,status,perms)
VALUES('领养码发码与启停管理',0,21,'','F','0','0','adoption:manage');

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT 1, menu_id FROM sys_menu WHERE perms='adoption:manage';
