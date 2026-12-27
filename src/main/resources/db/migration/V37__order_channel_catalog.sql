-- V37: 薪承订货渠道小程序 · ERP 商品/分类/库存同步与渠道订货基础表
-- 仅建表，不含 ERP 凭证；开放平台注册与权限开通后由后端定时任务写入。
-- 说明：ERP 时间字段以字符串原样保存（北京时间），水位按原值比较，避免时区转换误差。

-- 1. ERP 商品分类（goods_class_query.php：class_id / parent_id / is_leaf / class_name / path）
CREATE TABLE IF NOT EXISTS order_channel_class (
    class_id VARCHAR(64) PRIMARY KEY,
    parent_id VARCHAR(64) NOT NULL DEFAULT '',
    is_leaf INT NOT NULL DEFAULT 0,
    class_name VARCHAR(200) NOT NULL DEFAULT '',
    class_path VARCHAR(500) NOT NULL DEFAULT '',
    sort_no INT NOT NULL DEFAULT 0,
    erp_modified VARCHAR(32) DEFAULT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_occ_parent (parent_id),
    INDEX idx_occ_path (class_path)
);

-- 2. 商品/SKU 主档：ERP 同步字段 + 小程序自有展示字段
-- spec_no 对应旺店通商家编码（主键）；erp_spec_id 用于商家编码变更时的兜底映射
CREATE TABLE IF NOT EXISTS order_channel_product (
    spec_no VARCHAR(64) PRIMARY KEY,
    erp_spec_id VARCHAR(64) NOT NULL DEFAULT '',
    goods_no VARCHAR(64) NOT NULL DEFAULT '',
    erp_goods_id VARCHAR(64) NOT NULL DEFAULT '',
    goods_name VARCHAR(255) NOT NULL DEFAULT '',
    spec_name VARCHAR(255) NOT NULL DEFAULT '',
    barcode VARCHAR(64) NOT NULL DEFAULT '',
    class_id VARCHAR(64) NOT NULL DEFAULT '',
    class_name VARCHAR(200) NOT NULL DEFAULT '',
    brand_name VARCHAR(128) NOT NULL DEFAULT '',
    img_url VARCHAR(1000) NOT NULL DEFAULT '',
    cover_url VARCHAR(1000) NOT NULL DEFAULT '',
    gallery_json MEDIUMTEXT,
    specs_text VARCHAR(500) NOT NULL DEFAULT '',
    desc_text MEDIUMTEXT,
    cities_json VARCHAR(500) NOT NULL DEFAULT '',
    badge VARCHAR(32) NOT NULL DEFAULT '',
    sort_no INT NOT NULL DEFAULT 0,
    shelf_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    erp_active INT NOT NULL DEFAULT 1,
    erp_modified VARCHAR(32) DEFAULT NULL,
    sync_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_ocp_goods_no (goods_no),
    INDEX idx_ocp_erp_spec_id (erp_spec_id),
    INDEX idx_ocp_class_id (class_id),
    INDEX idx_ocp_barcode (barcode),
    INDEX idx_ocp_shelf (shelf_status, sort_no),
    INDEX idx_ocp_erp_modified (erp_modified)
);

-- 3. 条码索引：支持 goods_query.php 的 barcode_list 多条码与扫码 69 码查商品
CREATE TABLE IF NOT EXISTS order_channel_barcode (
    barcode VARCHAR(64) PRIMARY KEY,
    spec_no VARCHAR(64) NOT NULL,
    erp_spec_id VARCHAR(64) NOT NULL DEFAULT '',
    source VARCHAR(16) NOT NULL DEFAULT 'ERP',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_ocb_spec_no (spec_no)
);

-- 4. 库存：仅服务端可见，小程序接口不得返回具体数字
-- sync_stock 来自库存同步策略；avaliable_num / lock_num / stock_num 来自 stock_query.php 兜底
CREATE TABLE IF NOT EXISTS order_channel_stock (
    spec_no VARCHAR(64) PRIMARY KEY,
    sync_stock INT NOT NULL DEFAULT 0,
    avaliable_num INT NOT NULL DEFAULT 0,
    lock_num INT NOT NULL DEFAULT 0,
    stock_num INT NOT NULL DEFAULT 0,
    orderable VARCHAR(16) NOT NULL DEFAULT 'OUT',
    stock_source VARCHAR(32) NOT NULL DEFAULT '',
    stock_updated_at TIMESTAMP NULL DEFAULT NULL,
    erp_modified VARCHAR(32) DEFAULT NULL,
    sync_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_ocs_orderable (orderable),
    INDEX idx_ocs_updated_at (stock_updated_at)
);

-- 5. 下单预占：提交订单时强校验并预占，超时自动释放；request_id 保证幂等
CREATE TABLE IF NOT EXISTS order_channel_stock_reservation (
    id VARCHAR(64) PRIMARY KEY,
    order_no VARCHAR(64) NOT NULL,
    spec_no VARCHAR(64) NOT NULL,
    qty INT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'HELD',
    request_id VARBINARY(64) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_ocsr_request_spec (request_id, spec_no),
    INDEX idx_ocsr_order_no (order_no),
    INDEX idx_ocsr_status_expires (status, expires_at)
);

-- 6. 商品标签字典与关联：支撑运营批量打标（如「有展板」）
CREATE TABLE IF NOT EXISTS order_channel_tag (
    tag_code VARCHAR(64) PRIMARY KEY,
    tag_name VARCHAR(100) NOT NULL DEFAULT '',
    tag_color VARCHAR(32) NOT NULL DEFAULT '',
    sort_no INT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS order_channel_product_tag (
    spec_no VARCHAR(64) NOT NULL,
    tag_code VARCHAR(64) NOT NULL,
    operator VARCHAR(64) NOT NULL DEFAULT '',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (spec_no, tag_code),
    INDEX idx_ocup_tag (tag_code)
);

-- 7. 同步水位：按任务名记录批次、游标与失败状态；整批成功且 ack 成功后才推进
CREATE TABLE IF NOT EXISTS order_channel_sync_state (
    task_name VARCHAR(64) PRIMARY KEY,
    last_watermark VARCHAR(32) DEFAULT NULL,
    last_page_cursor INT NOT NULL DEFAULT 0,
    last_batch_no VARCHAR(64) DEFAULT NULL,
    last_success_at TIMESTAMP NULL DEFAULT NULL,
    last_status VARCHAR(16) NOT NULL DEFAULT 'IDLE',
    last_error VARCHAR(1000) DEFAULT NULL,
    consecutive_failures INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 8. 邀请码与渠道客户：邀请注册 + 手机号短信验证码 + 后台审核
-- 手机号仅存哈希（判重）与加密密文（业务联系），密钥走服务端环境变量，不入库明文或日志
CREATE TABLE IF NOT EXISTS order_channel_invitation (
    invite_code VARCHAR(64) PRIMARY KEY,
    created_by VARCHAR(64) NOT NULL DEFAULT '',
    max_uses INT NOT NULL DEFAULT 1,
    used_count INT NOT NULL DEFAULT 0,
    expires_at TIMESTAMP NULL DEFAULT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    remark VARCHAR(500) DEFAULT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS order_channel_customer (
    id VARCHAR(64) PRIMARY KEY,
    phone_hash CHAR(64) NOT NULL,
    phone_encrypted VARCHAR(256) NOT NULL DEFAULT '',
    openid VARCHAR(128) DEFAULT NULL,
    invite_code VARCHAR(64) NOT NULL DEFAULT '',
    customer_name VARCHAR(100) NOT NULL DEFAULT '',
    shop_name VARCHAR(200) NOT NULL DEFAULT '',
    audit_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    auditor VARCHAR(64) DEFAULT NULL,
    audit_time TIMESTAMP NULL DEFAULT NULL,
    audit_remark VARCHAR(500) DEFAULT NULL,
    sms_verified_at TIMESTAMP NULL DEFAULT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_occ_phone_hash (phone_hash),
    INDEX idx_occ_audit_status (audit_status),
    INDEX idx_occ_invite_code (invite_code),
    INDEX idx_occ_openid (openid)
);

-- 9. 订单头与明细：request_id 幂等；erp_order_no 用于 trade_push.php 回传后对账
CREATE TABLE IF NOT EXISTS order_channel_order (
    id VARCHAR(64) PRIMARY KEY,
    order_no VARCHAR(64) NOT NULL,
    customer_id VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED',
    erp_order_no VARCHAR(64) DEFAULT NULL,
    remark VARCHAR(1000) DEFAULT NULL,
    request_id VARBINARY(64) NOT NULL,
    total_qty INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_oco_order_no (order_no),
    UNIQUE KEY uk_oco_request (request_id, customer_id),
    INDEX idx_oco_customer_status (customer_id, status)
);

CREATE TABLE IF NOT EXISTS order_channel_order_item (
    id VARCHAR(64) PRIMARY KEY,
    order_no VARCHAR(64) NOT NULL,
    spec_no VARCHAR(64) NOT NULL,
    spec_name VARCHAR(255) NOT NULL DEFAULT '',
    goods_name VARCHAR(255) NOT NULL DEFAULT '',
    qty INT NOT NULL,
    item_remark VARCHAR(500) DEFAULT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_ocoi_order_no (order_no),
    INDEX idx_ocoi_spec_no (spec_no)
);
