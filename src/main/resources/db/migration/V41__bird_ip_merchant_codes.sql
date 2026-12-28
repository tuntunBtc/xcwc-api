-- Replace bird_ip_code dictionary with full merchant SKU codes (exact original case) + preserved legacy codes,
-- and update matched shop_product.ip_code values.

DELETE FROM sys_dict_data WHERE dict_type = 'bird_ip_code';

INSERT INTO sys_dict_data(dict_sort, dict_label, dict_value, dict_type, list_class, is_default, status, create_by, remark) VALUES
(1,  '桂花鸟', 'MR-ghn', 'bird_ip_code', 'primary', 'N', '0', 'admin', '杭州'),
(2,  '西湖小黄莺（佳莺鸟）', 'MR-llwy-jyn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(3,  '荷花鸟', 'MR-hhn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(4,  '荷叶灵羽（磁吸）', 'MR-lyn-hy-cx', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(5,  '灵羽鸟斗笠', 'MR-lyn-dl', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(6,  '定胜鹏鹏鸟', 'MR-dsppn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(7,  '东坡鸟', 'MR-dpn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(8,  '桃花鸟', 'MR-gts-thn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(9,  '白头高洁', 'MR-SN-btgj-cx', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(10, '道济小鸟（济公小鸟）', 'MR-djxn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(11, '雪檐雀', 'MR-xyq', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(12, '燕子（梨花春燕）', 'MR-yz', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(13, '剑客鸟', 'MR-jkn', 'bird_ip_code', 'default', 'N', '0', 'admin', '台州'),
(14, '戚家军鸟', 'MR-qjjn', 'bird_ip_code', 'default', 'N', '0', 'admin', '台州'),
(15, '枫音雀', 'MR-fyq', 'bird_ip_code', 'default', 'N', '0', 'admin', '苏州'),
(16, '竹风雀', 'MR-zfq', 'bird_ip_code', 'default', 'N', '0', 'admin', '苏州'),
(17, '老君山云间鸾鸟（青羽鸾鸟）', 'MR-yjln', 'bird_ip_code', 'default', 'N', '0', 'admin', '洛阳'),
(18, '爱情鸟右心', 'MR-aqn-y', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(19, '爱情鸟左心', 'MR-aqn-z', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(20, '天风鸟', 'MRn-tfn', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(21, '樱花鸟（磁吸款）', 'MRn-yhn-xc', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(22, '樱花鸟（无磁吸款）', 'MRn-yhn', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(23, '包拯鸟', 'MR-bzn', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(24, '如意小鸟', 'MR-ryxn', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(25, '牡丹鸟', 'MR-mdn', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(26, '橘子鸟', 'MR-jzn', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(27, '杭州星月鸟', 'MR-xyn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(28, '庐山状元鸟', 'MR-JX-zyn', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(29, '鸳鸯鸟', 'MR-LFT-yyn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(30, '良渚玉鸟咕咕', 'MR-LZ-yngg', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(31, '小德鸟', 'MR-dsg-xdn', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(32, '地铁报早鸟', 'MR-dtbzn', 'bird_ip_code', 'default', 'N', '0', 'admin', '杭州'),
(33, '麻雀', 'MR-SN-mq-cx', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(34, '灰喜鹊', 'MR-SN-hxq-cx', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(35, '梨花鹦鹉', 'MR-SN-yw-cx', 'bird_ip_code', 'default', 'N', '0', 'admin', ''),
(36, '爱情鸟（原编码）', 'ZJ-HZ-LOVE', 'bird_ip_code', 'info', 'N', '0', 'admin', '杭州'),
(37, '桃枝翠鸟', 'ZJ-HZ-TAOZHI-CUINIAO', 'bird_ip_code', 'info', 'N', '0', 'admin', '杭州'),
(38, '角鸡', 'ZJ-SX-JIAOJI', 'bird_ip_code', 'info', 'N', '0', 'admin', '绍兴'),
(39, '苏州小鸟毛绒', 'JS-SZ-XIAONIAO', 'bird_ip_code', 'info', 'N', '0', 'admin', '苏州');

-- Update matched shop_product_override.content_json $.ipCode (preserve ZJ-HZ-LOVE, ZJ-HZ-TAOZHI-CUINIAO, ZJ-SX-JIAOJI, JS-SZ-XIAONIAO, SX-XA-YJJ)
UPDATE shop_product_override
SET content_json = JSON_SET(content_json, '$.ipCode', CASE id
  WHEN 'hangzhou-guihua' THEN 'MR-ghn'
  WHEN 'hangzhou-xihu' THEN 'MR-llwy-jyn'
  WHEN 'hangzhou-hehua' THEN 'MR-hhn'
  WHEN 'hangzhou-jiangnan-lingyu' THEN 'MR-lyn-hy-cx'
  WHEN 'hangzhou-dingsheng-pengpeng' THEN 'MR-dsppn'
  WHEN 'hangzhou-dongpo' THEN 'MR-dpn'
  WHEN 'hangzhou-taohua' THEN 'MR-gts-thn'
  WHEN 'hangzhou-baitou-gaojie' THEN 'MR-SN-btgj-cx'
  WHEN 'hangzhou-jigong' THEN 'MR-djxn'
  WHEN 'hangzhou-xueyanque' THEN 'MR-xyq'
  WHEN 'hangzhou-lihua-chunyan' THEN 'MR-yz'
  WHEN 'taizhou-jianke' THEN 'MR-jkn'
  WHEN 'taizhou-qijiajun' THEN 'MR-qjjn'
  WHEN 'suzhou-fengyin' THEN 'MR-fyq'
  WHEN 'suzhou-zhufeng' THEN 'MR-zfq'
  WHEN 'luoyang-qingyu' THEN 'MR-yjln'
  ELSE JSON_UNQUOTE(JSON_EXTRACT(content_json, '$.ipCode'))
END)
WHERE id IN (
  'hangzhou-guihua','hangzhou-xihu','hangzhou-hehua','hangzhou-jiangnan-lingyu',
  'hangzhou-dingsheng-pengpeng','hangzhou-dongpo','hangzhou-taohua','hangzhou-baitou-gaojie',
  'hangzhou-jigong','hangzhou-xueyanque','hangzhou-lihua-chunyan','taizhou-jianke',
  'taizhou-qijiajun','suzhou-fengyin','suzhou-zhufeng','luoyang-qingyu'
);
