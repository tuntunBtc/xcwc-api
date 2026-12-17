-- V28: 随机旅行状态机、爱心罐头步数消耗、旅行特产库（含初始内置数据）与小鸟活动公告管理

CREATE TABLE bird_activity (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    summary VARCHAR(300) NOT NULL DEFAULT '',
    cover_url VARCHAR(512) NOT NULL DEFAULT '',
    content_html TEXT NOT NULL,
    start_at TIMESTAMP NULL,
    end_at TIMESTAMP NULL,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE travel_souvenir (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(80) NOT NULL,
    tier VARCHAR(16) NOT NULL,
    city_name VARCHAR(60) NOT NULL DEFAULT '',
    description VARCHAR(300) NOT NULL DEFAULT '',
    image_url VARCHAR(512) NOT NULL DEFAULT '',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE pet_travel_trip (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    user_id VARCHAR(32) NOT NULL,
    pet_id VARCHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    quality VARCHAR(16) NOT NULL,
    departure_steps INT NOT NULL DEFAULT 0,
    duration_hours INT NOT NULL,
    departed_at TIMESTAMP NOT NULL,
    return_at TIMESTAMP NOT NULL,
    help_triggered BOOLEAN NOT NULL DEFAULT FALSE,
    help_text VARCHAR(400) NOT NULL DEFAULT '',
    help_date VARCHAR(10) NOT NULL DEFAULT '',
    canned_sent BOOLEAN NOT NULL DEFAULT FALSE,
    canned_steps_spent INT NOT NULL DEFAULT 0,
    canned_sent_at TIMESTAMP NULL,
    souvenir_id VARCHAR(32) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_pet_travel_trip_user_pet ON pet_travel_trip(user_id, pet_id, created_at);

CREATE TABLE user_souvenir (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    user_id VARCHAR(32) NOT NULL,
    pet_id VARCHAR(64) NOT NULL,
    trip_id VARCHAR(32) NULL,
    souvenir_id VARCHAR(32) NOT NULL,
    status VARCHAR(16) NOT NULL,
    obtained_date VARCHAR(10) NOT NULL,
    claimed_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_user_souvenir_user_status ON user_souvenir(user_id, status, created_at);

CREATE TABLE user_step_spend (
    id VARCHAR(32) NOT NULL PRIMARY KEY,
    user_id VARCHAR(32) NOT NULL,
    business_date VARCHAR(10) NOT NULL,
    steps_spent INT NOT NULL,
    trip_id VARCHAR(32) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_user_step_spend_user_date ON user_step_spend(user_id, business_date);

-- 内置初始正经特产（达 7000 步或寄出爱心罐头可带回）
INSERT INTO travel_souvenir (id, code, name, tier, city_name, description, image_url, enabled, sort_order) VALUES
('sv000000000000000000000000000001', 'ZJ_HZ_DONGPOROU', '杭州东坡肉', 'specialty', '杭州', '油润酥烂、入口即化，小鸟特意打包带回来的江南招牌美味！', '', TRUE, 10),
('sv000000000000000000000000000002', 'ZJ_HZ_LONGJING', '西湖龙井', 'specialty', '杭州', '狮峰山清晨采摘的新茶，泡一杯满屋都是春天的清香。', '', TRUE, 20),
('sv000000000000000000000000000003', 'JS_SZ_BILUOCHUN', '姑苏碧螺春', 'specialty', '苏州', '小桥流水边挑的小罐名茶，带着淡淡花果香气。', '', TRUE, 30),
('sv000000000000000000000000000004', 'JS_NJ_YANSHUIYA', '南京盐水鸭', 'specialty', '南京', '皮白肉嫩、肥而不腻，小鸟一路忍着没偷吃！', '', TRUE, 40),
('sv000000000000000000000000000005', 'GX_GL_GUIHUAGAO', '桂林桂花糕', 'specialty', '桂林', '香甜软糯的桂花小点心，和桂花鸟特别配哟~', '', TRUE, 50),
('sv000000000000000000000000000006', 'SC_CD_CHADIAN', '成都熊猫茶点', 'specialty', '成都', '在宽窄巷子茶馆里淘来的可爱茶点礼盒。', '', TRUE, 60);

-- 内置初始穷游小物件（未达 7000 步且未寄爱心罐头时带回）
INSERT INTO travel_souvenir (id, code, name, tier, city_name, description, image_url, enabled, sort_order) VALUES
('sv000000000000000000000000000101', 'POOR_LEAF', '路边小树叶', 'poor', '路边', '步数不够买不起大礼，小鸟挑了半天捡回一片最好看的叶子送你~', '', TRUE, 110),
('sv000000000000000000000000000102', 'POOR_BOTTLE', '闪亮空瓶子', 'poor', '公园长椅', '路边捡到一只在太阳下闪闪发光的小玻璃瓶，小鸟觉得可酷了！', '', TRUE, 120),
('sv000000000000000000000000000103', 'POOR_PEBBLE', '圆溜溜小石子', 'poor', '溪边', '小鸟在溪边精挑细选的鹅卵石，摸起来冰冰凉凉。', '', TRUE, 130),
('sv000000000000000000000000000104', 'POOR_PINECONE', '掉落的小松果', 'poor', '林间小路', '风吹落的小松果，小鸟一路滚回小窝当作纪念品！', '', TRUE, 140);
