-- RuoYi standard dictionary tables (sys_dict_type & sys_dict_data) + permissions + initial seed data.
CREATE TABLE IF NOT EXISTS sys_dict_type (
    dict_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    dict_name VARCHAR(100) NOT NULL DEFAULT '',
    dict_type VARCHAR(100) NOT NULL DEFAULT '',
    status CHAR(1) NOT NULL DEFAULT '0',
    create_by VARCHAR(64) DEFAULT '',
    create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by VARCHAR(64) DEFAULT '',
    update_time TIMESTAMP NULL DEFAULT NULL,
    remark VARCHAR(500) DEFAULT NULL,
    UNIQUE KEY uk_sys_dict_type (dict_type)
);

CREATE TABLE IF NOT EXISTS sys_dict_data (
    dict_code BIGINT AUTO_INCREMENT PRIMARY KEY,
    dict_sort INT NOT NULL DEFAULT 0,
    dict_label VARCHAR(100) NOT NULL DEFAULT '',
    dict_value VARCHAR(100) NOT NULL DEFAULT '',
    dict_type VARCHAR(100) NOT NULL DEFAULT '',
    css_class VARCHAR(100) DEFAULT NULL,
    list_class VARCHAR(100) DEFAULT NULL,
    is_default CHAR(1) NOT NULL DEFAULT 'N',
    status CHAR(1) NOT NULL DEFAULT '0',
    create_by VARCHAR(64) DEFAULT '',
    create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_by VARCHAR(64) DEFAULT '',
    update_time TIMESTAMP NULL DEFAULT NULL,
    remark VARCHAR(500) DEFAULT NULL,
    INDEX idx_sys_dict_data_type (dict_type, dict_sort)
);

-- Dictionary permissions for admin role (role_id = 1)
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,menu_type,visible,status,perms) VALUES
('字典查询',0,30,'','F','0','0','system:dict:list'),
('字典详情',0,31,'','F','0','0','system:dict:query'),
('字典新增',0,32,'','F','0','0','system:dict:add'),
('字典修改',0,33,'','F','0','0','system:dict:edit'),
('字典删除',0,34,'','F','0','0','system:dict:remove');

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT 1, menu_id FROM sys_menu
WHERE perms IN ('system:dict:list','system:dict:query','system:dict:add','system:dict:edit','system:dict:remove');

-- Seed standard dictionary types
INSERT INTO sys_dict_type(dict_name,dict_type,status,create_by,remark) VALUES
('系统开关','sys_normal_disable','0','admin','系统开关状态列表'),
('城市编码','bird_city_code','0','admin','国标 GB/T 2260 省级代码 + 城市简拼，用于商品与品牌 IP 城市编码'),
('品牌 IP 编码','bird_ip_code','0','admin','品牌 IP 标准编码字典，编辑品牌 IP 时下拉选用');

-- Seed sys_normal_disable
INSERT INTO sys_dict_data(dict_sort,dict_label,dict_value,dict_type,list_class,is_default,status,create_by,remark) VALUES
(1,'正常','0','sys_normal_disable','primary','Y','0','admin','正常状态'),
(2,'停用','1','sys_normal_disable','danger','N','0','admin','停用状态');

-- Seed bird_city_code (all 26 cities from BrandCityCodes)
INSERT INTO sys_dict_data(dict_sort,dict_label,dict_value,dict_type,list_class,is_default,status,create_by,remark) VALUES
(1,'杭州','ZJ-HZ','bird_city_code','default','N','0','admin','浙江杭州'),
(2,'宁波','ZJ-NB','bird_city_code','default','N','0','admin','浙江宁波'),
(3,'温州','ZJ-WZ','bird_city_code','default','N','0','admin','浙江温州'),
(4,'嘉兴','ZJ-JX','bird_city_code','default','N','0','admin','浙江嘉兴'),
(5,'湖州','ZJ-HUZ','bird_city_code','default','N','0','admin','浙江湖州'),
(6,'绍兴','ZJ-SX','bird_city_code','default','N','0','admin','浙江绍兴'),
(7,'金华','ZJ-JH','bird_city_code','default','N','0','admin','浙江金华'),
(8,'衢州','ZJ-QZ','bird_city_code','default','N','0','admin','浙江衢州'),
(9,'舟山','ZJ-ZS','bird_city_code','default','N','0','admin','浙江舟山'),
(10,'台州','ZJ-TZ','bird_city_code','default','N','0','admin','浙江台州'),
(11,'丽水','ZJ-LS','bird_city_code','default','N','0','admin','浙江丽水'),
(12,'南京','JS-NJ','bird_city_code','default','N','0','admin','江苏南京'),
(13,'苏州','JS-SZ','bird_city_code','default','N','0','admin','江苏苏州'),
(14,'扬州','JS-YZ','bird_city_code','default','N','0','admin','江苏扬州'),
(15,'北京','BJ','bird_city_code','default','N','0','admin','直辖市北京'),
(16,'上海','SH','bird_city_code','default','N','0','admin','直辖市上海'),
(17,'天津','TJ','bird_city_code','default','N','0','admin','直辖市天津'),
(18,'重庆','CQ','bird_city_code','default','N','0','admin','直辖市重庆'),
(19,'广州','GD-GZ','bird_city_code','default','N','0','admin','广东广州'),
(20,'深圳','GD-SZ','bird_city_code','default','N','0','admin','广东深圳'),
(21,'黄山','AH-HS','bird_city_code','default','N','0','admin','安徽黄山'),
(22,'成都','SC-CD','bird_city_code','default','N','0','admin','四川成都'),
(23,'西安','SN-XA','bird_city_code','default','N','0','admin','陕西西安（国标 SN 区分山西 SX）'),
(24,'武汉','HB-WH','bird_city_code','default','N','0','admin','湖北武汉'),
(25,'长沙','HN-CS','bird_city_code','default','N','0','admin','湖南长沙'),
(26,'洛阳','HA-LY','bird_city_code','default','N','0','admin','河南洛阳（国标 HA）');

-- Seed bird_ip_code (standard brand IP codes)
INSERT INTO sys_dict_data(dict_sort,dict_label,dict_value,dict_type,list_class,is_default,status,create_by,remark) VALUES
(1,'桂花鸟','ZJ-HZ-GUIHUA','bird_ip_code','primary','N','0','admin','杭州'),
(2,'西湖小黄莺','ZJ-HZ-XIHU','bird_ip_code','default','N','0','admin','杭州'),
(3,'荷叶灵羽','ZJ-HZ-JIANGNAN-LINGYU','bird_ip_code','default','N','0','admin','杭州'),
(4,'定胜鹏鹏鸟','ZJ-HZ-DINGSHENG-PENGPENG','bird_ip_code','default','N','0','admin','杭州'),
(5,'桃花鸟','ZJ-HZ-TAOHUA','bird_ip_code','default','N','0','admin','杭州'),
(6,'桃枝翠鸟','ZJ-HZ-TAOZHI-CUINIAO','bird_ip_code','default','N','0','admin','杭州'),
(7,'荷花鸟','ZJ-HZ-HEHUA','bird_ip_code','default','N','0','admin','杭州'),
(8,'东坡鸟','ZJ-HZ-DONGPO','bird_ip_code','default','N','0','admin','杭州'),
(9,'爱情鸟','ZJ-HZ-LOVE','bird_ip_code','default','N','0','admin','杭州'),
(10,'白头高洁','ZJ-HZ-BAITOU-GAOJIE','bird_ip_code','default','N','0','admin','杭州'),
(11,'枫音雀','JS-SZ-FENGYIN','bird_ip_code','default','N','0','admin','苏州'),
(12,'竹风雀','JS-SZ-ZHUFENG','bird_ip_code','default','N','0','admin','苏州'),
(13,'苏州小鸟','JS-SZ-XIAONIAO','bird_ip_code','default','N','0','admin','苏州'),
(14,'青羽鸾鸟','HA-LY-QINGYU','bird_ip_code','default','N','0','admin','洛阳'),
(15,'剑客小鸟','ZJ-TZ-JIANKE','bird_ip_code','default','N','0','admin','台州'),
(16,'角鸡','ZJ-SX-JIAOJI','bird_ip_code','default','N','0','admin','绍兴');
