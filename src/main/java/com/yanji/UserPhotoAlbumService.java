package com.yanji;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cloud-persisted user check-in photo album backed by MySQL metadata + OSS URLs.
 */
@Service
public class UserPhotoAlbumService {
    private static final int MAX_ALBUM_LIMIT = 100;
    private static final int MAX_LABEL_LENGTH = 64;
    private static final Pattern ID_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{8,64}$");
    private static final Pattern SAFE_IMAGE_URL = Pattern.compile(
        "^https://(?:assets|api)\\.xinchengip\\.com/(?:test/)?bird/v1/oss/uploads/[a-f0-9]{32}\\.(?:png|jpe?g|webp|avif)$",
        Pattern.CASE_INSENSITIVE
    );

    public record CreatePhotoRequest(
        String id,
        String birdId,
        String styleId,
        String label,
        String imageUrl,
        Long createdAt
    ) {}

    private final JdbcTemplate db;
    private final RegistrationService users;

    public UserPhotoAlbumService(JdbcTemplate db, RegistrationService users) {
        this.db = db;
        this.users = users;
    }

    public Map<String, Object> list(String authHeader) {
        String userId = users.userId(authHeader);
        var rows = db.queryForList(
            "SELECT id, bird_id, style_id, label, image_url, created_at_ms "
                + "FROM user_photo_album WHERE user_id = ? AND is_deleted = 0 "
                + "ORDER BY created_at_ms DESC, id DESC LIMIT ?",
            userId,
            MAX_ALBUM_LIMIT
        );
        List<Map<String, Object>> items = new ArrayList<>(rows.size());
        for (var row : rows) {
            items.add(toDto(row));
        }
        return Map.of("items", items, "total", items.size(), "limit", MAX_ALBUM_LIMIT);
    }

    @Transactional
    public Map<String, Object> create(String authHeader, CreatePhotoRequest body) {
        String userId = users.userId(authHeader);
        if (body == null) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "ALBUM_BODY_REQUIRED", "缺少合照参数");
        }
        String imageUrl = body.imageUrl() == null ? "" : body.imageUrl().strip();
        if (!SAFE_IMAGE_URL.matcher(imageUrl).matches()) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "ALBUM_IMAGE_URL_INVALID", "合照图片地址无效");
        }
        String id = (body.id() != null && ID_PATTERN.matcher(body.id().strip()).matches())
            ? body.id().strip()
            : ("ph_" + UUID.randomUUID().toString().replace("-", ""));
        String birdId = clean(body.birdId(), 64, "");
        String styleId = clean(body.styleId(), 32, "natural");
        String label = clean(body.label(), MAX_LABEL_LENGTH, "在路上");
        long createdAtMs = (body.createdAt() != null && body.createdAt() > 0)
            ? body.createdAt()
            : System.currentTimeMillis();

        var existing = db.queryForList(
            "SELECT id, bird_id, style_id, label, image_url, created_at_ms "
                + "FROM user_photo_album WHERE id = ? AND user_id = ? AND is_deleted = 0",
            id,
            userId
        );
        if (!existing.isEmpty()) {
            return Map.of("item", toDto(existing.getFirst()), "created", false);
        }

        Integer count = db.queryForObject(
            "SELECT COUNT(1) FROM user_photo_album WHERE user_id = ? AND is_deleted = 0",
            Integer.class,
            userId
        );
        if (count != null && count >= MAX_ALBUM_LIMIT) {
            throw new RegistrationService.Failure(HttpStatus.CONFLICT, "ALBUM_FULL", "云端相册已满（最多 100 张），请先清理旧合照");
        }

        db.update(
            "INSERT INTO user_photo_album(id, user_id, bird_id, style_id, label, image_url, created_at_ms, is_deleted) "
                + "VALUES(?, ?, ?, ?, ?, ?, ?, 0) "
                + "ON DUPLICATE KEY UPDATE image_url = VALUES(image_url), label = VALUES(label), is_deleted = 0",
            id, userId, birdId, styleId, label, imageUrl, createdAtMs
        );

        var saved = new LinkedHashMap<String, Object>();
        saved.put("id", id);
        saved.put("birdId", birdId);
        saved.put("styleId", styleId);
        saved.put("label", label);
        saved.put("imageUrl", imageUrl);
        saved.put("createdAt", createdAtMs);
        return Map.of("item", saved, "created", true);
    }

    @Transactional
    public void remove(String authHeader, String id) {
        String userId = users.userId(authHeader);
        if (id == null || !ID_PATTERN.matcher(id.strip()).matches()) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "ALBUM_ID_INVALID", "合照记录 ID 无效");
        }
        db.update(
            "UPDATE user_photo_album SET is_deleted = 1 WHERE id = ? AND user_id = ?",
            id.strip(),
            userId
        );
    }

    private static Map<String, Object> toDto(Map<String, Object> row) {
        var out = new LinkedHashMap<String, Object>();
        out.put("id", row.get("id"));
        out.put("birdId", row.get("bird_id"));
        out.put("styleId", row.get("style_id"));
        out.put("label", row.get("label"));
        out.put("imageUrl", row.get("image_url"));
        out.put("createdAt", ((Number) row.get("created_at_ms")).longValue());
        return out;
    }

    private static String clean(String value, int maxLen, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        String trimmed = value.strip();
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }
}
