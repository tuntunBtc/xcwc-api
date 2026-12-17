package com.yanji;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BirdActivityService {
    private final JdbcTemplate db;
    private final AdminAccess access;
    private final ContentService content;
    private final Clock clock;

    public BirdActivityService(JdbcTemplate db, AdminAccess access, ContentService content, Clock clock) {
        this.db = db;
        this.access = access;
        this.content = content;
        this.clock = clock;
    }

    public record ActivityInput(
        String title,
        String summary,
        String coverUrl,
        String contentHtml,
        String startAt,
        String endAt,
        Boolean published,
        Integer sortOrder
    ) {}

    private RegistrationService.Failure fail(HttpStatus status, String code, String message) {
        return new RegistrationService.Failure(status, code, message);
    }

    private Instant parseInstantOrNull(String value, String field) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value.trim());
        } catch (Exception e) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_ACTIVITY_TIME", "时间格式不正确：" + field);
        }
    }

    private Map<String, Object> toMap(Map<String, Object> row, boolean includeContent) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", row.get("id"));
        out.put("title", row.get("title"));
        out.put("summary", row.get("summary") == null ? "" : row.get("summary"));
        out.put("coverUrl", row.get("cover_url") == null ? "" : row.get("cover_url"));
        if (includeContent) {
            out.put("contentHtml", row.get("content_html") == null ? "" : row.get("content_html"));
        }
        Timestamp start = (Timestamp) row.get("start_at");
        Timestamp end = (Timestamp) row.get("end_at");
        Timestamp created = (Timestamp) row.get("created_at");
        Timestamp updated = (Timestamp) row.get("updated_at");
        out.put("startAt", start == null ? null : start.toInstant().toString());
        out.put("endAt", end == null ? null : end.toInstant().toString());
        out.put("published", Boolean.TRUE.equals(row.get("published")) || Integer.valueOf(1).equals(row.get("published")));
        out.put("sortOrder", row.get("sort_order") == null ? 0 : ((Number) row.get("sort_order")).intValue());
        out.put("createdAt", created == null ? null : created.toInstant().toString());
        out.put("updatedAt", updated == null ? null : updated.toInstant().toString());
        return out;
    }

    public Map<String, Object> publicList() {
        Instant now = clock.instant();
        var rows = db.queryForList(
            "SELECT id, title, summary, cover_url, start_at, end_at, published, sort_order, created_at, updated_at " +
            "FROM bird_activity WHERE published = TRUE ORDER BY sort_order DESC, created_at DESC"
        );
        List<Map<String, Object>> items = new ArrayList<>();
        for (var row : rows) {
            Timestamp start = (Timestamp) row.get("start_at");
            Timestamp end = (Timestamp) row.get("end_at");
            if (start != null && now.isBefore(start.toInstant())) continue;
            if (end != null && now.isAfter(end.toInstant())) continue;
            items.add(toMap(row, false));
        }
        return Map.of("items", items);
    }

    public Map<String, Object> publicDetail(String id) {
        var rows = db.queryForList("SELECT * FROM bird_activity WHERE id = ? AND published = TRUE", id);
        if (rows.isEmpty()) throw fail(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "活动不存在或已下架");
        return toMap(rows.getFirst(), true);
    }

    public Map<String, Object> adminList() {
        access.require("content:read");
        var rows = db.queryForList("SELECT * FROM bird_activity ORDER BY sort_order DESC, updated_at DESC");
        List<Map<String, Object>> items = new ArrayList<>();
        for (var row : rows) items.add(toMap(row, true));
        return Map.of("items", items);
    }

    private void validateInput(ActivityInput input) {
        if (input == null || input.title() == null || input.title().isBlank() || input.title().trim().length() > 120) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_ACTIVITY_TITLE", "请填写 1-120 字的活动标题");
        }
        if (input.contentHtml() == null || input.contentHtml().isBlank() || input.contentHtml().length() > 50000) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_ACTIVITY_CONTENT", "请填写活动富文本内容");
        }
        if (input.summary() != null && input.summary().length() > 300) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_ACTIVITY_SUMMARY", "摘要不能超过 300 字");
        }
        if (input.coverUrl() != null && input.coverUrl().length() > 512) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_ACTIVITY_COVER", "封面链接过长");
        }
    }

    @Transactional
    public Map<String, Object> create(ActivityInput input) {
        var actor = access.require("content:edit");
        validateInput(input);
        Instant start = parseInstantOrNull(input.startAt(), "startAt");
        Instant end = parseInstantOrNull(input.endAt(), "endAt");
        if (start != null && end != null && end.isBefore(start)) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_ACTIVITY_RANGE", "结束时间不能早于开始时间");
        }
        String id = UUID.randomUUID().toString().replace("-", "");
        Timestamp now = Timestamp.from(clock.instant());
        db.update(
            "INSERT INTO bird_activity(id, title, summary, cover_url, content_html, start_at, end_at, published, sort_order, created_at, updated_at) " +
            "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id,
            input.title().trim(),
            input.summary() == null ? "" : input.summary().trim(),
            input.coverUrl() == null ? "" : input.coverUrl().trim(),
            input.contentHtml(),
            start == null ? null : Timestamp.from(start),
            end == null ? null : Timestamp.from(end),
            Boolean.TRUE.equals(input.published()),
            input.sortOrder() == null ? 0 : input.sortOrder(),
            now,
            now
        );
        content.audit(actor, "ACTIVITY_CREATE", id);
        return toMap(db.queryForMap("SELECT * FROM bird_activity WHERE id = ?", id), true);
    }

    @Transactional
    public Map<String, Object> update(String id, ActivityInput input) {
        var actor = access.require("content:edit");
        validateInput(input);
        Instant start = parseInstantOrNull(input.startAt(), "startAt");
        Instant end = parseInstantOrNull(input.endAt(), "endAt");
        if (start != null && end != null && end.isBefore(start)) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_ACTIVITY_RANGE", "结束时间不能早于开始时间");
        }
        Timestamp now = Timestamp.from(clock.instant());
        int updated = db.update(
            "UPDATE bird_activity SET title=?, summary=?, cover_url=?, content_html=?, start_at=?, end_at=?, published=?, sort_order=?, updated_at=? WHERE id=?",
            input.title().trim(),
            input.summary() == null ? "" : input.summary().trim(),
            input.coverUrl() == null ? "" : input.coverUrl().trim(),
            input.contentHtml(),
            start == null ? null : Timestamp.from(start),
            end == null ? null : Timestamp.from(end),
            Boolean.TRUE.equals(input.published()),
            input.sortOrder() == null ? 0 : input.sortOrder(),
            now,
            id
        );
        if (updated != 1) throw fail(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "活动不存在");
        content.audit(actor, "ACTIVITY_UPDATE", id);
        return toMap(db.queryForMap("SELECT * FROM bird_activity WHERE id = ?", id), true);
    }

    @Transactional
    public Map<String, Object> toggle(String id, boolean published) {
        var actor = access.require("content:edit");
        int updated = db.update(
            "UPDATE bird_activity SET published=?, updated_at=? WHERE id=?",
            published,
            Timestamp.from(clock.instant()),
            id
        );
        if (updated != 1) throw fail(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "活动不存在");
        content.audit(actor, published ? "ACTIVITY_PUBLISH" : "ACTIVITY_UNPUBLISH", id);
        return toMap(db.queryForMap("SELECT * FROM bird_activity WHERE id = ?", id), true);
    }

    @Transactional
    public void delete(String id) {
        var actor = access.require("content:edit");
        int deleted = db.update("DELETE FROM bird_activity WHERE id = ?", id);
        if (deleted != 1) throw fail(HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "活动不存在");
        content.audit(actor, "ACTIVITY_DELETE", id);
    }
}
