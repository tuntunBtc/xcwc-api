package com.yanji;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RuoYi-compatible dictionary management service backed by sys_dict_type & sys_dict_data. */
@Service
public class AdminDictService {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);
    private final JdbcTemplate db;
    private final AdminAccess access;

    public AdminDictService(JdbcTemplate db, AdminAccess access) {
        this.db = db;
        this.access = access;
    }

    private static String formatTs(Object v) {
        if (v == null) return null;
        if (v instanceof Timestamp ts) return FMT.format(ts.toInstant());
        if (v instanceof Instant ins) return FMT.format(ins);
        return String.valueOf(v);
    }

    private static Map<String, Object> toTypeDto(Map<String, Object> row) {
        var out = new LinkedHashMap<String, Object>();
        out.put("dictId", ((Number) row.get("dict_id")).longValue());
        out.put("dictName", row.get("dict_name"));
        out.put("dictType", row.get("dict_type"));
        out.put("status", row.get("status"));
        out.put("createBy", row.get("create_by"));
        out.put("createTime", formatTs(row.get("create_time")));
        out.put("updateBy", row.get("update_by"));
        out.put("updateTime", formatTs(row.get("update_time")));
        out.put("remark", row.get("remark"));
        return out;
    }

    private static Map<String, Object> toDataDto(Map<String, Object> row) {
        var out = new LinkedHashMap<String, Object>();
        out.put("dictCode", ((Number) row.get("dict_code")).longValue());
        out.put("dictSort", ((Number) row.get("dict_sort")).intValue());
        out.put("dictLabel", row.get("dict_label"));
        out.put("dictValue", row.get("dict_value"));
        out.put("dictType", row.get("dict_type"));
        out.put("cssClass", row.get("css_class"));
        out.put("listClass", row.get("list_class"));
        out.put("isDefault", row.get("is_default"));
        out.put("status", row.get("status"));
        out.put("createBy", row.get("create_by"));
        out.put("createTime", formatTs(row.get("create_time")));
        out.put("updateBy", row.get("update_by"));
        out.put("updateTime", formatTs(row.get("update_time")));
        out.put("remark", row.get("remark"));
        return out;
    }

    private static String clean(String v, int maxLen) {
        if (v == null) return "";
        String s = v.strip();
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    public Map<String, Object> listTypes(String dictName, String dictType, String status, int pageNum, int pageSize) {
        access.require("system:dict:list");
        int page = Math.max(1, pageNum);
        int size = Math.min(100, Math.max(1, pageSize));
        var where = new StringBuilder(" WHERE 1=1");
        var args = new ArrayList<Object>();
        if (dictName != null && !dictName.isBlank()) {
            where.append(" AND dict_name LIKE ?");
            args.add("%" + dictName.strip() + "%");
        }
        if (dictType != null && !dictType.isBlank()) {
            where.append(" AND dict_type LIKE ?");
            args.add("%" + dictType.strip() + "%");
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND status = ?");
            args.add(status.strip());
        }
        long total = db.queryForObject("SELECT COUNT(*) FROM sys_dict_type" + where, Long.class, args.toArray());
        var pageArgs = new ArrayList<Object>(args);
        pageArgs.add(size);
        pageArgs.add((page - 1) * size);
        var rows = db.queryForList(
            "SELECT dict_id,dict_name,dict_type,status,create_by,create_time,update_by,update_time,remark FROM sys_dict_type"
                + where + " ORDER BY dict_id ASC LIMIT ? OFFSET ?",
            pageArgs.toArray());
        var list = rows.stream().map(AdminDictService::toTypeDto).toList();
        return Map.of("code", 200, "msg", "查询成功", "rows", list, "total", total);
    }

    public Map<String, Object> optionSelect() {
        access.require("system:dict:list");
        var rows = db.queryForList(
            "SELECT dict_id,dict_name,dict_type,status,create_by,create_time,update_by,update_time,remark FROM sys_dict_type ORDER BY dict_id ASC");
        return Map.of("code", 200, "msg", "操作成功", "data", rows.stream().map(AdminDictService::toTypeDto).toList());
    }

    public Map<String, Object> getType(long dictId) {
        access.require("system:dict:query");
        var rows = db.queryForList(
            "SELECT dict_id,dict_name,dict_type,status,create_by,create_time,update_by,update_time,remark FROM sys_dict_type WHERE dict_id=?",
            dictId);
        if (rows.isEmpty()) return Map.of("code", 500, "msg", "字典类型不存在");
        return Map.of("code", 200, "msg", "操作成功", "data", toTypeDto(rows.getFirst()));
    }

    @Transactional
    public Map<String, Object> createType(Map<String, Object> body) {
        var actor = access.require("system:dict:add");
        String name = clean((String) body.get("dictName"), 100);
        String type = clean((String) body.get("dictType"), 100);
        String status = "1".equals(body.get("status")) ? "1" : "0";
        String remark = clean((String) body.get("remark"), 500);
        if (name.isEmpty() || !type.matches("[a-zA-Z0-9_-]{1,100}")) {
            return Map.of("code", 500, "msg", "字典名称不能为空，字典类型仅支持字母、数字、下划线或短横线");
        }
        int exists = db.queryForObject("SELECT COUNT(*) FROM sys_dict_type WHERE dict_type=?", Integer.class, type);
        if (exists > 0) {
            return Map.of("code", 500, "msg", "新增字典'" + name + "'失败，字典类型已存在");
        }
        db.update(
            "INSERT INTO sys_dict_type(dict_name,dict_type,status,create_by,remark) VALUES(?,?,?,?,?)",
            name, type, status, actor.username(), remark.isEmpty() ? null : remark);
        return Map.of("code", 200, "msg", "操作成功");
    }

    @Transactional
    public Map<String, Object> updateType(Map<String, Object> body) {
        var actor = access.require("system:dict:edit");
        Object rawId = body.get("dictId");
        if (!(rawId instanceof Number n)) return Map.of("code", 500, "msg", "缺少字典编号");
        long dictId = n.longValue();
        var oldRows = db.queryForList("SELECT dict_type FROM sys_dict_type WHERE dict_id=?", dictId);
        if (oldRows.isEmpty()) return Map.of("code", 500, "msg", "字典类型不存在");
        String oldType = String.valueOf(oldRows.getFirst().get("dict_type"));
        String name = clean((String) body.get("dictName"), 100);
        String type = clean((String) body.get("dictType"), 100);
        String status = "1".equals(body.get("status")) ? "1" : "0";
        String remark = clean((String) body.get("remark"), 500);
        if (name.isEmpty() || !type.matches("[a-zA-Z0-9_-]{1,100}")) {
            return Map.of("code", 500, "msg", "字典名称不能为空，字典类型仅支持字母、数字、下划线或短横线");
        }
        int dup = db.queryForObject("SELECT COUNT(*) FROM sys_dict_type WHERE dict_type=? AND dict_id<>?", Integer.class, type, dictId);
        if (dup > 0) return Map.of("code", 500, "msg", "修改字典'" + name + "'失败，字典类型已存在");
        db.update(
            "UPDATE sys_dict_type SET dict_name=?,dict_type=?,status=?,update_by=?,update_time=CURRENT_TIMESTAMP,remark=? WHERE dict_id=?",
            name, type, status, actor.username(), remark.isEmpty() ? null : remark, dictId);
        if (!oldType.equals(type)) {
            db.update("UPDATE sys_dict_data SET dict_type=? WHERE dict_type=?", type, oldType);
        }
        return Map.of("code", 200, "msg", "操作成功");
    }

    @Transactional
    public Map<String, Object> deleteTypes(List<Long> dictIds) {
        access.require("system:dict:remove");
        for (Long id : dictIds) {
            var rows = db.queryForList("SELECT dict_name,dict_type FROM sys_dict_type WHERE dict_id=?", id);
            if (rows.isEmpty()) continue;
            String dictType = String.valueOf(rows.getFirst().get("dict_type"));
            String dictName = String.valueOf(rows.getFirst().get("dict_name"));
            int count = db.queryForObject("SELECT COUNT(*) FROM sys_dict_data WHERE dict_type=?", Integer.class, dictType);
            if (count > 0) {
                return Map.of("code", 500, "msg", dictName + "已分配字典数据，请先删除数据项后再删除该类型");
            }
            db.update("DELETE FROM sys_dict_type WHERE dict_id=?", id);
        }
        return Map.of("code", 200, "msg", "操作成功");
    }

    public Map<String, Object> refreshCache() {
        access.require("system:dict:remove");
        return Map.of("code", 200, "msg", "操作成功");
    }

    public Map<String, Object> listData(String dictType, String dictLabel, String status, int pageNum, int pageSize) {
        access.require("system:dict:list");
        int page = Math.max(1, pageNum);
        int size = Math.min(200, Math.max(1, pageSize));
        var where = new StringBuilder(" WHERE 1=1");
        var args = new ArrayList<Object>();
        if (dictType != null && !dictType.isBlank()) {
            where.append(" AND dict_type = ?");
            args.add(dictType.strip());
        }
        if (dictLabel != null && !dictLabel.isBlank()) {
            where.append(" AND dict_label LIKE ?");
            args.add("%" + dictLabel.strip() + "%");
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND status = ?");
            args.add(status.strip());
        }
        long total = db.queryForObject("SELECT COUNT(*) FROM sys_dict_data" + where, Long.class, args.toArray());
        var pageArgs = new ArrayList<Object>(args);
        pageArgs.add(size);
        pageArgs.add((page - 1) * size);
        var rows = db.queryForList(
            "SELECT dict_code,dict_sort,dict_label,dict_value,dict_type,css_class,list_class,is_default,status,create_by,create_time,update_by,update_time,remark FROM sys_dict_data"
                + where + " ORDER BY dict_sort ASC, dict_code ASC LIMIT ? OFFSET ?",
            pageArgs.toArray());
        return Map.of("code", 200, "msg", "查询成功", "rows", rows.stream().map(AdminDictService::toDataDto).toList(), "total", total);
    }

    public Map<String, Object> dataByType(String dictType) {
        access.require("content:read");
        var rows = db.queryForList(
            "SELECT dict_code,dict_sort,dict_label,dict_value,dict_type,css_class,list_class,is_default,status,create_by,create_time,update_by,update_time,remark FROM sys_dict_data WHERE dict_type=? AND status='0' ORDER BY dict_sort ASC, dict_code ASC",
            dictType);
        return Map.of("code", 200, "msg", "操作成功", "data", rows.stream().map(AdminDictService::toDataDto).toList());
    }

    public Map<String, Object> getData(long dictCode) {
        access.require("system:dict:query");
        var rows = db.queryForList(
            "SELECT dict_code,dict_sort,dict_label,dict_value,dict_type,css_class,list_class,is_default,status,create_by,create_time,update_by,update_time,remark FROM sys_dict_data WHERE dict_code=?",
            dictCode);
        if (rows.isEmpty()) return Map.of("code", 500, "msg", "字典数据不存在");
        return Map.of("code", 200, "msg", "操作成功", "data", toDataDto(rows.getFirst()));
    }

    @Transactional
    public Map<String, Object> createData(Map<String, Object> body) {
        var actor = access.require("system:dict:add");
        String dictType = clean((String) body.get("dictType"), 100);
        String label = clean((String) body.get("dictLabel"), 100);
        String value = clean((String) body.get("dictValue"), 100);
        int sort = body.get("dictSort") instanceof Number n ? n.intValue() : 0;
        String cssClass = clean((String) body.get("cssClass"), 100);
        String listClass = clean((String) body.get("listClass"), 100);
        String status = "1".equals(body.get("status")) ? "1" : "0";
        String remark = clean((String) body.get("remark"), 500);
        if (dictType.isEmpty() || label.isEmpty() || value.isEmpty()) {
            return Map.of("code", 500, "msg", "字典类型、数据标签和数据键值均不能为空");
        }
        db.update(
            "INSERT INTO sys_dict_data(dict_sort,dict_label,dict_value,dict_type,css_class,list_class,is_default,status,create_by,remark) VALUES(?,?,?,?,?,?,'N',?,?,?)",
            sort, label, value, dictType, cssClass.isEmpty() ? null : cssClass, listClass.isEmpty() ? "default" : listClass, status, actor.username(), remark.isEmpty() ? null : remark);
        return Map.of("code", 200, "msg", "操作成功");
    }

    @Transactional
    public Map<String, Object> updateData(Map<String, Object> body) {
        var actor = access.require("system:dict:edit");
        if (!(body.get("dictCode") instanceof Number n)) return Map.of("code", 500, "msg", "缺少字典编码");
        long dictCode = n.longValue();
        String label = clean((String) body.get("dictLabel"), 100);
        String value = clean((String) body.get("dictValue"), 100);
        int sort = body.get("dictSort") instanceof Number s ? s.intValue() : 0;
        String cssClass = clean((String) body.get("cssClass"), 100);
        String listClass = clean((String) body.get("listClass"), 100);
        String status = "1".equals(body.get("status")) ? "1" : "0";
        String remark = clean((String) body.get("remark"), 500);
        if (label.isEmpty() || value.isEmpty()) {
            return Map.of("code", 500, "msg", "数据标签和数据键值不能为空");
        }
        int updated = db.update(
            "UPDATE sys_dict_data SET dict_sort=?,dict_label=?,dict_value=?,css_class=?,list_class=?,status=?,update_by=?,update_time=CURRENT_TIMESTAMP,remark=? WHERE dict_code=?",
            sort, label, value, cssClass.isEmpty() ? null : cssClass, listClass.isEmpty() ? "default" : listClass, status, actor.username(), remark.isEmpty() ? null : remark, dictCode);
        if (updated == 0) return Map.of("code", 500, "msg", "字典数据不存在");
        return Map.of("code", 200, "msg", "操作成功");
    }

    @Transactional
    public Map<String, Object> deleteData(List<Long> dictCodes) {
        access.require("system:dict:remove");
        for (Long code : dictCodes) {
            db.update("DELETE FROM sys_dict_data WHERE dict_code=?", code);
        }
        return Map.of("code", 200, "msg", "操作成功");
    }
}
