package com.yanji;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class ShopProductOverrides {
    record Entry(ShopCatalogService.Product product, boolean enabled, boolean deleted, long version) {}

    private final JdbcTemplate db;
    private final ObjectMapper mapper;

    ShopProductOverrides(JdbcTemplate db, ObjectMapper mapper) {
        this.db = db;
        this.mapper = mapper;
    }

    List<Entry> list() {
        return db.query("SELECT content_json, enabled, deleted, version FROM shop_product_override", this::row);
    }

    List<Entry> listForUpdate() {
        return db.query("SELECT content_json, enabled, deleted, version FROM shop_product_override FOR UPDATE", this::row);
    }

    Optional<Entry> find(String id) {
        return db.query("SELECT content_json, enabled, deleted, version FROM shop_product_override WHERE id=?", this::row, id)
            .stream().findFirst();
    }

    void insert(Entry entry) {
        db.update("INSERT INTO shop_product_override(id,content_json,enabled,deleted,version) VALUES(?,?,?,?,?)",
            entry.product().id(), json(entry), entry.enabled(), entry.deleted(), entry.version());
    }

    boolean replace(Entry entry, long expectedVersion) {
        return db.update("UPDATE shop_product_override SET content_json=?,enabled=?,deleted=?,version=? WHERE id=? AND deleted=FALSE AND version=?",
            json(entry), entry.enabled(), entry.deleted(), entry.version(), entry.product().id(), expectedVersion) == 1;
    }

    boolean replaceStatus(Entry entry, long expectedVersion) {
        return db.update("UPDATE shop_product_override SET enabled=?,version=? WHERE id=? AND deleted=FALSE AND version=?",
            entry.enabled(), entry.version(), entry.product().id(), expectedVersion) == 1;
    }

    private Entry row(ResultSet row, int index) throws SQLException {
        try {
            var product = mapper.readValue(row.getString("content_json"), ShopCatalogService.Product.class);
            return new Entry(product, row.getBoolean("enabled"), row.getBoolean("deleted"), row.getLong("version"));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("商城商品记录无法读取", error);
        }
    }

    private String json(Entry entry) {
        try {
            ObjectNode stored = mapper.valueToTree(entry.product());
            stored.put("price", entry.product().price());
            stored.put("originalPrice", entry.product().originalPrice());
            if (entry.product().brandIpId() != null) stored.put("brandIpId", entry.product().brandIpId());
            return mapper.writeValueAsString(stored);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("商城商品记录无法写入", error);
        }
    }
}
