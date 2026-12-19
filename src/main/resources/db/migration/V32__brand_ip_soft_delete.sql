ALTER TABLE brand_ip_revision ADD COLUMN deleted_at TIMESTAMP NULL DEFAULT NULL;
CREATE INDEX idx_brand_ip_revision_deleted ON brand_ip_revision(deleted_at);
