package com.yanji;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RuoYi-compatible parameter configuration service backed by sys_config. */
@Service
public class AdminConfigService {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);
    private final JdbcTemplate db;
    private final AdminAccess access;

    public AdminConfigService(JdbcTemplate db, AdminAccess access) {
        this.db = db;
        this.access = access;
    }

    private static String formatTs(Object v) {
        if (v == null) return null;
        if (v instanceof Timestamp ts) return FMT.format(ts.toInstant());
        if (v instanceof Instant ins) return FMT.format(ins);
        return String.valueOf(v);
    }

    private static String clean(Object v, int maxLen) {
        if (v == null) return "";
        String s = String.valueOf(v).strip();
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private static Map<String, Object> toDto(Map<String, Object> row) {
        var out = new LinkedHashMap<String, Object>();
        out.put("configId", ((Number) row.get("config_id")).longValue());
        out.put("configName", row.get("config_name"));
        out.put("configKey", row.get("config_key"));
        out.put("configValue", row.get("config_value"));
        out.put("configType", row.get("config_type"));
        out.put("createBy", row.get("create_by"));
        out.put("createTime", formatTs(row.get("create_time")));
        out.put("updateBy", row.get("update_by"));
        out.put("updateTime", formatTs(row.get("update_time")));
        out.put("remark", row.get("remark"));
        return out;
    }

    public Map<String, Object> list(String configName, String configKey, String configType, int pageNum, int pageSize) {
        access.require("system:config:list");
        int page = Math.max(1, pageNum);
        int size = Math.min(100, Math.max(1, pageSize));
        var where = new StringBuilder(" WHERE 1=1");
        var args = new ArrayList<Object>();
        if (configName != null && !configName.isBlank()) {
            where.append(" AND config_name LIKE ?");
            args.add("%" + configName.strip() + "%");
        }
        if (configKey != null && !configKey.isBlank()) {
            where.append(" AND config_key LIKE ?");
            args.add("%" + configKey.strip() + "%");
        }
        if (configType != null && !configType.isBlank()) {
            where.append(" AND config_type = ?");
            args.add(configType.strip());
        }
        Long totalObj = db.queryForObject("SELECT COUNT(*) FROM sys_config" + where, Long.class, args.toArray());
        long total = totalObj == null ? 0L : totalObj;
        var pageArgs = new ArrayList<Object>(args);
        pageArgs.add(size);
        pageArgs.add((page - 1) * size);
        var rows = db.queryForList(
            "SELECT config_id, config_name, config_key, config_value, config_type, create_by, create_time, update_by, update_time, remark " +
                "FROM sys_config" + where + " ORDER BY config_id ASC LIMIT ? OFFSET ?",
            pageArgs.toArray()
        );
        var list = new ArrayList<Map<String, Object>>(rows.size());
        for (var r : rows) list.add(toDto(r));
        var out = new LinkedHashMap<String, Object>();
        out.put("code", 200);
        out.put("msg", "查询成功");
        out.put("rows", list);
        out.put("total", total);
        return out;
    }

    public Map<String, Object> get(long configId) {
        access.require("system:config:query");
        var rows = db.queryForList(
            "SELECT config_id, config_name, config_key, config_value, config_type, create_by, create_time, update_by, update_time, remark " +
                "FROM sys_config WHERE config_id = ?",
            configId
        );
        if (rows.isEmpty()) return Map.of("code", 500, "msg", "参数不存在");
        return Map.of("code", 200, "msg", "操作成功", "data", toDto(rows.get(0)));
    }

    public Map<String, Object> byKey(String configKey) {
        access.require("system:config:list");
        String key = clean(configKey, 100);
        var rows = db.queryForList("SELECT config_value FROM sys_config WHERE config_key = ? LIMIT 1", key);
        String val = rows.isEmpty() ? "" : String.valueOf(rows.get(0).get("config_value"));
        return Map.of("code", 200, "msg", val);
    }

    @Transactional
    public Map<String, Object> create(Map<String, Object> body) {
        var actor = access.require("system:config:add");
        String name = clean(body.get("configName"), 100);
        String key = clean(body.get("configKey"), 100);
        String val = clean(body.get("configValue"), 10000);
        String type = "Y".equalsIgnoreCase(clean(body.get("configType"), 1)) ? "Y" : "N";
        String remark = clean(body.get("remark"), 500);
        if (name.isEmpty() || key.isEmpty()) return Map.of("code", 500, "msg", "参数名称和参数键名不能为空");
        Integer dup = db.queryForObject("SELECT COUNT(*) FROM sys_config WHERE config_key = ?", Integer.class, key);
        if (dup != null && dup > 0) return Map.of("code", 500, "msg", "新增参数'" + name + "'失败，参数键名已存在");
        db.update(
            "INSERT INTO sys_config(config_name, config_key, config_value, config_type, create_by, remark) VALUES(?, ?, ?, ?, ?, ?)",
            name, key, val, type, actor.username(), remark
        );
        return Map.of("code", 200, "msg", "新增成功");
    }

    @Transactional
    public Map<String, Object> update(Map<String, Object> body) {
        var actor = access.require("system:config:edit");
        Object idObj = body.get("configId");
        if (!(idObj instanceof Number n)) return Map.of("code", 500, "msg", "缺少参数主键");
        long id = n.longValue();
        String name = clean(body.get("configName"), 100);
        String key = clean(body.get("configKey"), 100);
        String val = clean(body.get("configValue"), 10000);
        String type = "Y".equalsIgnoreCase(clean(body.get("configType"), 1)) ? "Y" : "N";
        String remark = clean(body.get("remark"), 500);
        if (name.isEmpty() || key.isEmpty()) return Map.of("code", 500, "msg", "参数名称和参数键名不能为空");
        Integer dup = db.queryForObject("SELECT COUNT(*) FROM sys_config WHERE config_key = ? AND config_id <> ?", Integer.class, key, id);
        if (dup != null && dup > 0) return Map.of("code", 500, "msg", "修改参数'" + name + "'失败，参数键名已存在");
        int updated = db.update(
            "UPDATE sys_config SET config_name = ?, config_key = ?, config_value = ?, config_type = ?, update_by = ?, update_time = CURRENT_TIMESTAMP, remark = ? WHERE config_id = ?",
            name, key, val, type, actor.username(), remark, id
        );
        if (updated == 0) return Map.of("code", 500, "msg", "参数不存在");
        return Map.of("code", 200, "msg", "修改成功");
    }

    @Transactional
    public Map<String, Object> delete(List<Long> configIds) {
        access.require("system:config:remove");
        if (configIds == null || configIds.isEmpty()) return Map.of("code", 200, "msg", "删除成功");
        for (Long id : configIds) {
            var rows = db.queryForList("SELECT config_name, config_type FROM sys_config WHERE config_id = ?", id);
            if (!rows.isEmpty() && "Y".equals(rows.get(0).get("config_type"))) {
                return Map.of("code", 500, "msg", "内置参数【" + rows.get(0).get("config_name") + "】不能删除");
            }
            db.update("DELETE FROM sys_config WHERE config_id = ?", id);
        }
        return Map.of("code", 200, "msg", "删除成功");
    }

    public Map<String, Object> refreshCache() {
        access.require("system:config:remove");
        return Map.of("code", 200, "msg", "刷新成功");
    }
}
