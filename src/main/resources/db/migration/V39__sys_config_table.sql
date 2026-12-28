-- RuoYi standard parameter config table (sys_config) + sys_yes_no dict + permissions + initial bird parameters.
CREATE TABLE IF NOT EXISTS sys_config (
    config_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    config_name VARCHAR(100) NOT NULL DEFAULT '',
    config_key VARCHAR(100) NOT NULL DEFAULT '',
    config_value VARCHAR(2000) NOT NULL DEFAULT '',
    config_type CHAR(1) NOT NULL DEFAULT 'N',
    create_by VARCHAR(64) DEFAULT '',
    create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by VARCHAR(64) DEFAULT '',
    update_time TIMESTAMP NULL DEFAULT NULL,
    remark VARCHAR(500) DEFAULT NULL,
    UNIQUE KEY uk_sys_config_key (config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Seed sys_yes_no dictionary (required by RuoYi system/config UI)
INSERT IGNORE INTO sys_dict_type(dict_name, dict_type, status, create_by, remark) VALUES
('系统是否', 'sys_yes_no', '0', 'admin', '系统是否列表');

INSERT INTO sys_dict_data(dict_sort, dict_label, dict_value, dict_type, list_class, is_default, status, create_by, remark)
SELECT * FROM (
    SELECT 1 AS dict_sort, '是' AS dict_label, 'Y' AS dict_value, 'sys_yes_no' AS dict_type, 'primary' AS list_class, 'Y' AS is_default, '0' AS status, 'admin' AS create_by, '系统默认是' AS remark
    UNION ALL SELECT 2, '否', 'N', 'sys_yes_no', 'danger', 'N', '0', 'admin', '系统默认否'
) AS seed
WHERE NOT EXISTS (
    SELECT 1 FROM sys_dict_data d WHERE d.dict_type = 'sys_yes_no' AND d.dict_value = seed.dict_value
);

-- Parameter config permissions for admin role (role_id = 1)
INSERT INTO sys_menu(menu_name, parent_id, order_num, path, menu_type, visible, status, perms)
SELECT * FROM (
    SELECT '参数查询' AS menu_name, 0 AS parent_id, 35 AS order_num, '' AS path, 'F' AS menu_type, '0' AS visible, '0' AS status, 'system:config:list' AS perms
    UNION ALL SELECT '参数详情', 0, 36, '', 'F', '0', '0', 'system:config:query'
    UNION ALL SELECT '参数新增', 0, 37, '', 'F', '0', '0', 'system:config:add'
    UNION ALL SELECT '参数修改', 0, 38, '', 'F', '0', '0', 'system:config:edit'
    UNION ALL SELECT '参数删除', 0, 39, '', 'F', '0', '0', 'system:config:remove'
) AS m
WHERE NOT EXISTS (SELECT 1 FROM sys_menu e WHERE e.perms = m.perms);

INSERT IGNORE INTO sys_role_menu(role_id, menu_id)
SELECT 1, menu_id FROM sys_menu
WHERE perms IN ('system:config:list','system:config:query','system:config:add','system:config:edit','system:config:remove');

-- Initial useful business parameters
INSERT IGNORE INTO sys_config(config_name, config_key, config_value, config_type, create_by, remark) VALUES
('默认领养成功动画 URL', 'bird.adopt.default_video_url', 'https://assets.xinchengip.com/bird/v1/oss/uploads/c9fe41e1a3a44877b6a3bfef69255bc2.mp4', 'Y', 'admin', '未单独配置领养庆祝视频的 IP 默认播放此动画（桂花鸟）'),
('默认空窝背景图 URL', 'bird.nest.default_empty_bg_url', 'https://api.xinchengip.com/bird/v1/content/assets/64d02f24a8bbc712a3f53d1f2588119e', 'Y', 'admin', '小鸟外出或寄礼物且未配置专属空窝背景时使用'),
('微信小店 AppID', 'bird.wx_store.appid', 'wx405e1f83291dfe91', 'Y', 'admin', '薪承文化微信小店 AppID，用于小程序内跳转商品详情'),
('小程序商店入口开关', 'bird.shop.enabled', 'true', 'Y', 'admin', 'true 开启 / false 隐藏小程序商店入口'),
('小鸟外出旅行步数阈值', 'bird.travel.depart_steps_threshold', '2000', 'N', 'admin', '今日步数达到该阈值后可触发小鸟外出旅行');
