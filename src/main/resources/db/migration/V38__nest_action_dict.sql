-- Seed nest interaction animation action dictionary (nest_action_code).
INSERT IGNORE INTO sys_dict_type(dict_name, dict_type, status, create_by, remark) VALUES
('小窝互动动作', 'nest_action_code', '0', 'admin', '小窝互动动画视频名称与标准编码（KEY），样式属性标明分组（daily/food/emotion）；内置动作默认展示，新增动作从本字典下拉选择');

INSERT INTO sys_dict_data(dict_sort, dict_label, dict_value, dict_type, css_class, list_class, is_default, status, create_by, remark)
SELECT * FROM (
    SELECT 1 AS dict_sort, '清醒待机' AS dict_label, 'awake_idle' AS dict_value, 'nest_action_code' AS dict_type, 'daily' AS css_class, 'primary' AS list_class, 'Y' AS is_default, '0' AS status, 'admin' AS create_by, '日常陪伴 · 默认固定' AS remark
    UNION ALL SELECT 2, '趴下入睡', 'fall_asleep', 'nest_action_code', 'daily', 'primary', 'Y', '0', 'admin', '日常陪伴 · 默认固定'
    UNION ALL SELECT 3, '睡眠待机', 'sleep_idle', 'nest_action_code', 'daily', 'primary', 'Y', '0', 'admin', '日常陪伴 · 默认固定'
    UNION ALL SELECT 4, '触摸唤醒', 'wake_up', 'nest_action_code', 'daily', 'primary', 'Y', '0', 'admin', '日常陪伴 · 默认固定'
    UNION ALL SELECT 5, '吃饭', 'eat', 'nest_action_code', 'food', 'success', 'Y', '0', 'admin', '饮食照料 · 默认固定'
    UNION ALL SELECT 6, '喝水', 'drink', 'nest_action_code', 'food', 'success', 'Y', '0', 'admin', '饮食照料 · 默认固定'
    UNION ALL SELECT 7, '吃饱喝足', 'food_fed_happy', 'nest_action_code', 'emotion', 'success', 'Y', '0', 'admin', '情绪表达 · 默认固定（喂食/喂水满足反应）'
    UNION ALL SELECT 8, '吃零食', 'food_eat_snack', 'nest_action_code', 'food', 'success', 'N', '0', 'admin', '饮食照料 · 投喂零食'
    UNION ALL SELECT 9, '饿肚子', 'food_hungry', 'nest_action_code', 'food', 'warning', 'N', '0', 'admin', '饮食照料 · 饥饿提示'
    UNION ALL SELECT 10, '口渴', 'food_thirsty', 'nest_action_code', 'food', 'warning', 'N', '0', 'admin', '饮食照料 · 口渴提示'
    UNION ALL SELECT 11, '生气', 'angry', 'nest_action_code', 'emotion', 'danger', 'Y', '0', 'admin', '情绪表达 · 默认固定'
    UNION ALL SELECT 12, '开心雀跃', 'emotion_happy_jump', 'nest_action_code', 'emotion', 'info', 'N', '0', 'admin', '情绪表达 · 开心欢呼'
    UNION ALL SELECT 13, '害羞撒娇', 'emotion_shy_cute', 'nest_action_code', 'emotion', 'info', 'N', '0', 'admin', '情绪表达 · 害羞卖萌'
    UNION ALL SELECT 14, '委屈大哭', 'emotion_cry_sad', 'nest_action_code', 'emotion', 'info', 'N', '0', 'admin', '情绪表达 · 委屈哭泣'
    UNION ALL SELECT 15, '好奇歪头', 'emotion_curious_tilt', 'nest_action_code', 'emotion', 'info', 'N', '0', 'admin', '情绪表达 · 好奇打量'
    UNION ALL SELECT 16, '欢迎回家', 'emotion_welcome_home', 'nest_action_code', 'emotion', 'info', 'N', '0', 'admin', '情绪表达 · 归巢迎接'
    UNION ALL SELECT 17, '领养庆祝', 'emotion_adopt_celebrate', 'nest_action_code', 'emotion', 'info', 'Y', '0', 'admin', '情绪表达 · 默认固定（未配置时默认沿用桂花鸟领养动画）'
    UNION ALL SELECT 18, '告别出行', 'emotion_travel_bye', 'nest_action_code', 'emotion', 'info', 'N', '0', 'admin', '情绪表达 · 出门旅行挥手'
) AS seed
WHERE NOT EXISTS (
    SELECT 1 FROM sys_dict_data d WHERE d.dict_type = 'nest_action_code' AND d.dict_value = seed.dict_value
);
