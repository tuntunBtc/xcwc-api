CREATE TABLE shop_product_override (
    id VARCHAR(64) PRIMARY KEY,
    content_json MEDIUMTEXT NOT NULL,
    enabled BOOLEAN NOT NULL,
    deleted BOOLEAN NOT NULL,
    version BIGINT NOT NULL
);
