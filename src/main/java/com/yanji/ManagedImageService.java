package com.yanji;

import java.sql.Timestamp;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ManagedImageService {
    private static final Pattern KEY_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9-]{0,63}$");
    private static final Pattern ASSET_ID_PATTERN = Pattern.compile("^[0-9a-f]{32}$");

    private final JdbcTemplate db;
    private final AdminAccess access;
    private final ContentService content;

    public ManagedImageService(JdbcTemplate db, AdminAccess access, ContentService content) {
        this.db = db;
        this.access = access;
        this.content = content;
    }

    public record ImageInput(String name, String key, String category, String assetId, String remark) {}
    public record PublicImage(String id, String key, String assetId, String mime, String originalName, long updatedAtMillis) {}

    public Map<String, Object> adminList(int page, int pageSize, String query, String category) {
        access.require("content:read");
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(100, pageSize));
        int offset = (safePage - 1) * safeSize;

        StringBuilder where = new StringBuilder("WHERE deleted_at IS NULL");
        List<Object> params = new ArrayList<>();
        if (category != null && !category.trim().isEmpty()) {
            where.append(" AND category = ?");
            params.add(category.trim());
        }
        if (query != null && !query.trim().isEmpty()) {
            String like = "%" + query.trim() + "%";
            where.append(" AND (name LIKE ? OR image_key LIKE ? OR remark LIKE ?)");
            params.add(like);
            params.add(like);
            params.add(like);
        }

        Long totalObj = db.queryForObject(
            "SELECT COUNT(*) FROM bird_managed_image " + where,
            Long.class,
            params.toArray()
        );
        long total = totalObj == null ? 0L : totalObj;

        List<Object> listParams = new ArrayList<>(params);
        listParams.add(safeSize);
        listParams.add(offset);

        List<Map<String, Object>> rows = db.queryForList(
            "SELECT id, image_key, name, category, asset_id, remark, mime, width, height, size_bytes, original_name, created_at, updated_at " +
                "FROM bird_managed_image " + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
            listParams.toArray()
        );

        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            items.add(toItem(r));
        }

        List<String> categories = db.queryForList(
            "SELECT DISTINCT category FROM bird_managed_image WHERE deleted_at IS NULL AND category <> '' ORDER BY category ASC",
            String.class
        );

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("total", total);
        out.put("page", safePage);
        out.put("pageSize", safeSize);
        out.put("categories", categories);
        return out;
    }

    @Transactional
    public Map<String, Object> adminCreate(ImageInput input) {
        access.require("content:edit");
        Validated v = validate(input);

        Integer exists = db.queryForObject(
            "SELECT COUNT(*) FROM bird_managed_image WHERE image_key_lower = ? AND deleted_at IS NULL",
            Integer.class,
            v.keyLower
        );
        if (exists != null && exists > 0) {
            throw ContentService.failure(HttpStatus.CONFLICT, "IMAGE_KEY_DUPLICATE");
        }

        Map<String, Object> asset = loadAssetMeta(v.assetId);
        String id = UUID.randomUUID().toString().replace("-", "");
        db.update(
            "INSERT INTO bird_managed_image (id, image_key, image_key_lower, name, category, asset_id, remark, mime, width, height, size_bytes, original_name) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id, v.key, v.keyLower, v.name, v.category, v.assetId, v.remark,
            str(asset.get("mime")), num(asset.get("width")), num(asset.get("height")),
            longNum(asset.get("size_bytes")), str(asset.get("original_name"))
        );
        return adminGet(id);
    }

    @Transactional
    public Map<String, Object> adminUpdate(String id, ImageInput input) {
        access.require("content:edit");
        if (id == null || id.trim().isEmpty()) {
            throw ContentService.failure(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND");
        }
        List<Map<String, Object>> existing = db.queryForList(
            "SELECT id FROM bird_managed_image WHERE id = ? AND deleted_at IS NULL",
            id.trim()
        );
        if (existing.isEmpty()) {
            throw ContentService.failure(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND");
        }

        Validated v = validate(input);
        Integer conflict = db.queryForObject(
            "SELECT COUNT(*) FROM bird_managed_image WHERE image_key_lower = ? AND deleted_at IS NULL AND id <> ?",
            Integer.class,
            v.keyLower,
            id.trim()
        );
        if (conflict != null && conflict > 0) {
            throw ContentService.failure(HttpStatus.CONFLICT, "IMAGE_KEY_DUPLICATE");
        }

        Map<String, Object> asset = loadAssetMeta(v.assetId);
        db.update(
            "UPDATE bird_managed_image SET image_key = ?, image_key_lower = ?, name = ?, category = ?, asset_id = ?, remark = ?, " +
                "mime = ?, width = ?, height = ?, size_bytes = ?, original_name = ? WHERE id = ? AND deleted_at IS NULL",
            v.key, v.keyLower, v.name, v.category, v.assetId, v.remark,
            str(asset.get("mime")), num(asset.get("width")), num(asset.get("height")),
            longNum(asset.get("size_bytes")), str(asset.get("original_name")),
            id.trim()
        );
        return adminGet(id.trim());
    }

    @Transactional
    public void adminDelete(String id) {
        access.require("content:edit");
        if (id == null || id.trim().isEmpty()) {
            throw ContentService.failure(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND");
        }
        int updated = db.update(
            "UPDATE bird_managed_image SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND deleted_at IS NULL",
            id.trim()
        );
        if (updated == 0) {
            throw ContentService.failure(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND");
        }
    }

    public PublicImage resolvePublicImage(String key) {
        if (key == null || !KEY_PATTERN.matcher(key.trim()).matches()) {
            throw ContentService.failure(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND");
        }
        List<Map<String, Object>> rows = db.queryForList(
            "SELECT id, image_key, asset_id, mime, original_name, updated_at FROM bird_managed_image " +
                "WHERE image_key_lower = ? AND deleted_at IS NULL LIMIT 1",
            key.trim().toLowerCase(Locale.ROOT)
        );
        if (rows.isEmpty()) {
            throw ContentService.failure(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND");
        }
        Map<String, Object> r = rows.get(0);
        String mime = str(r.get("mime"));
        String assetId = str(r.get("asset_id"));
        if (mime.isEmpty()) {
            mime = str(content.assetRow(assetId).get("mime"));
        }
        long ts = 0L;
        Object u = r.get("updated_at");
        if (u instanceof Timestamp t) ts = t.getTime();
        return new PublicImage(str(r.get("id")), str(r.get("image_key")), assetId, mime, str(r.get("original_name")), ts);
    }

    public byte[] readManagedBytes(String assetId) {
        return content.readManagedAsset(assetId);
    }

    private Map<String, Object> adminGet(String id) {
        List<Map<String, Object>> rows = db.queryForList(
            "SELECT id, image_key, name, category, asset_id, remark, mime, width, height, size_bytes, original_name, created_at, updated_at " +
                "FROM bird_managed_image WHERE id = ? AND deleted_at IS NULL LIMIT 1",
            id
        );
        if (rows.isEmpty()) throw ContentService.failure(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND");
        return toItem(rows.get(0));
    }

    private Map<String, Object> loadAssetMeta(String assetId) {
        Map<String, Object> row = content.assetRow(assetId);
        String mime = str(row.get("mime"));
        if (!mime.startsWith("image/")) {
            throw ContentService.failure(HttpStatus.BAD_REQUEST, "ASSET_FORMAT_UNSUPPORTED");
        }
        return row;
    }

    private record Validated(String name, String key, String keyLower, String category, String assetId, String remark) {}

    private Validated validate(ImageInput input) {
        if (input == null) throw ContentService.failure(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_NAME");
        String name = input.name() == null ? "" : input.name().trim();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 100) {
            throw ContentService.failure(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_NAME");
        }
        String key = input.key() == null ? "" : input.key().trim();
        if (!KEY_PATTERN.matcher(key).matches()) {
            throw ContentService.failure(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_KEY");
        }
        String assetId = input.assetId() == null ? "" : input.assetId().trim();
        if (!ASSET_ID_PATTERN.matcher(assetId).matches()) {
            throw ContentService.failure(HttpStatus.BAD_REQUEST, "IMAGE_ASSET_REQUIRED");
        }
        String category = input.category() == null ? "" : input.category().trim();
        if (category.codePointCount(0, category.length()) > 40) {
            throw ContentService.failure(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_CATEGORY");
        }
        String remark = input.remark() == null ? "" : input.remark().trim();
        if (remark.codePointCount(0, remark.length()) > 500) {
            throw ContentService.failure(HttpStatus.BAD_REQUEST, "INVALID_REMARK");
        }
        return new Validated(name, key, key.toLowerCase(Locale.ROOT), category, assetId, remark);
    }

    private Map<String, Object> toItem(Map<String, Object> r) {
        String key = str(r.get("image_key"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", str(r.get("id")));
        m.put("key", key);
        m.put("name", str(r.get("name")));
        m.put("category", str(r.get("category")));
        m.put("assetId", str(r.get("asset_id")));
        m.put("remark", str(r.get("remark")));
        m.put("mime", str(r.get("mime")));
        m.put("width", num(r.get("width")));
        m.put("height", num(r.get("height")));
        m.put("sizeBytes", longNum(r.get("size_bytes")));
        m.put("originalName", str(r.get("original_name")));
        m.put("publicPath", "/bird/v1/images/" + key);
        m.put("createdAt", formatTs(r.get("created_at")));
        m.put("updatedAt", formatTs(r.get("updated_at")));
        return m;
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private static int num(Object o) { return o instanceof Number n ? n.intValue() : 0; }
    private static long longNum(Object o) { return o instanceof Number n ? n.longValue() : 0L; }
    private static String formatTs(Object o) {
        if (o instanceof Timestamp t) return t.toInstant().toString();
        return o == null ? "" : String.valueOf(o);
    }
}
