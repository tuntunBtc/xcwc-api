package com.yanji;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Operational read-only queries for consumer users and physical birdCode ownership/history.
 * Strictly guarded by adoption:read permission; never exposes raw OpenID, phone numbers, or diary text.
 */
@Service
public class AdminAdoptionService {
    private static final String OFFICIAL_APPID = "wx7e9b75e352f0ef30";
    private static final String TEST_APPID = "wx4f4b2df4a761b88d";
    private static final Pattern BIRD_CODE_PARAM = Pattern.compile("(?:[?&#]|^)birdCode=([^&#\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CODE_PATTERN = Pattern.compile("[A-Z]{2,4}-[A-Z0-9]{2,8}-[A-Za-z0-9]{6,24}");

    private final JdbcTemplate db;
    private final AdminAccess access;
    private final ObjectMapper json;

    public AdminAdoptionService(JdbcTemplate db, AdminAccess access, ObjectMapper json) {
        this.db = db;
        this.access = access;
        this.json = json;
    }

    static String extractBirdCode(String raw) {
        if (raw == null) return "";
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) return "";
        String decoded = trimmed;
        for (int i = 0; i < 2; i++) {
            try {
                String next = URLDecoder.decode(decoded, StandardCharsets.UTF_8);
                if (next.equals(decoded)) break;
                decoded = next;
            } catch (IllegalArgumentException e) {
                break;
            }
        }
        Matcher m = BIRD_CODE_PARAM.matcher(decoded);
        if (m.find()) {
            return m.group(1).strip();
        }
        Matcher codeMatch = CODE_PATTERN.matcher(decoded);
        if (codeMatch.find() && (decoded.contains("http://") || decoded.contains("https://") || decoded.contains("weixin://") || decoded.contains("register.html"))) {
            return codeMatch.group().strip();
        }
        return trimmed;
    }

    private static String decodeVarbinary(Object raw) {
        if (raw == null) return "";
        if (raw instanceof byte[] bytes) return new String(bytes, StandardCharsets.UTF_8);
        return raw.toString();
    }

    private static String sourceCode(Object wxAppIdRaw, Object wxOpenIdRaw) {
        String appId = decodeVarbinary(wxAppIdRaw);
        String openId = decodeVarbinary(wxOpenIdRaw);
        if (OFFICIAL_APPID.equals(appId)) return "OFFICIAL";
        if (TEST_APPID.equals(appId)) return "TEST";
        if (!appId.isEmpty() || !openId.isEmpty()) return "OTHER";
        return "PASSWORD";
    }

    private static String sourceLabel(String code) {
        return switch (code) {
            case "OFFICIAL" -> "正式小程序";
            case "TEST" -> "独立测试号";
            case "OTHER" -> "其他微信端";
            default -> "账号密码";
        };
    }

    private static Instant toInstant(Object ts) {
        if (ts instanceof Timestamp t) return t.toInstant();
        if (ts instanceof Instant i) return i;
        return null;
    }

    private Map<String, Map<String, Object>> publishedCharacters() {
        var pubs = db.queryForList(
            "SELECT r.payload FROM content_workspace w JOIN content_release r ON r.id=w.published_id WHERE w.id=1",
            String.class);
        Map<String, Map<String, Object>> map = new HashMap<>();
        if (pubs.isEmpty() || pubs.getFirst() == null) return map;
        try {
            JsonNode root = json.readTree(pubs.getFirst());
            for (JsonNode c : root.path("characters")) {
                String id = c.path("id").asText("");
                if (!id.isEmpty()) {
                    map.put(id, Map.of(
                        "name", c.path("name").asText(""),
                        "adoptionEnabled", c.path("adoptionEnabled").asBoolean(false)
                    ));
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    public Map<String, Object> listUsers(String userIdQuery, String sourceFilter, String hasBirdFilter, int page, int size) {
        access.require("adoption:read");
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));

        var rows = db.queryForList("""
            SELECT u.id, u.wx_appid, u.wx_openid, u.created_at,
                   COUNT(CASE WHEN h.released_at IS NULL THEN h.id END) AS active_count,
                   COUNT(h.id) AS history_count,
                   MAX(h.adopted_at) AS last_adopted_at
            FROM app_user u
            LEFT JOIN bird_binding_history h ON h.user_id = u.id
            GROUP BY u.id, u.wx_appid, u.wx_openid, u.created_at
            ORDER BY u.created_at DESC, u.id DESC
            """);

        String trimmedId = userIdQuery == null ? "" : userIdQuery.strip();
        String normSource = sourceFilter == null ? "" : sourceFilter.strip().toUpperCase(Locale.ROOT);
        String normHasBird = hasBirdFilter == null ? "" : hasBirdFilter.strip().toLowerCase(Locale.ROOT);

        List<Map<String, Object>> filtered = new ArrayList<>();
        for (var r : rows) {
            String uid = (String) r.get("id");
            String src = sourceCode(r.get("wx_appid"), r.get("wx_openid"));
            int activeCount = ((Number) r.get("active_count")).intValue();
            int historyCount = ((Number) r.get("history_count")).intValue();

            if (!trimmedId.isEmpty() && !uid.equals(trimmedId)) continue;
            if (!normSource.isEmpty() && !"ALL".equals(normSource) && !normSource.equals(src)) continue;
            if ("true".equals(normHasBird) && activeCount <= 0) continue;
            if ("false".equals(normHasBird) && activeCount > 0) continue;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("userId", uid);
            item.put("wechatSource", src);
            item.put("wechatSourceLabel", sourceLabel(src));
            item.put("createdAt", toInstant(r.get("created_at")));
            item.put("activeBirdCount", activeCount);
            item.put("historyCount", historyCount);
            item.put("lastAdoptedAt", toInstant(r.get("last_adopted_at")));
            filtered.add(item);
        }

        int total = filtered.size();
        int from = Math.min((safePage - 1) * safeSize, total);
        int to = Math.min(from + safeSize, total);
        return Map.of(
            "items", filtered.subList(from, to),
            "total", total,
            "page", safePage,
            "size", safeSize
        );
    }

    public Map<String, Object> userDetail(String userId) {
        access.require("adoption:read");
        var users = db.queryForList("SELECT id, wx_appid, wx_openid, created_at FROM app_user WHERE id=?", userId);
        if (users.isEmpty()) {
            throw new RegistrationService.Failure(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "未找到该用户");
        }
        var u = users.getFirst();
        String src = sourceCode(u.get("wx_appid"), u.get("wx_openid"));
        var chars = publishedCharacters();

        var bindings = db.queryForList("""
            SELECT h.binding_id, h.bird_id, COALESCE(current_binding.nickname, h.nickname) AS nickname, h.adopted_at, h.released_at, h.restored,
                   b.bird_code, b.type_name, b.city_code, b.city_name, b.active AS entity_active,
                   ce.character_id
            FROM bird_binding_history h
            LEFT JOIN bird_binding current_binding ON current_binding.id=h.binding_id AND h.released_at IS NULL
            JOIN bird b ON b.id = h.bird_id
            LEFT JOIN content_entity ce ON ce.bird_id = b.id
            WHERE h.user_id = ?
            ORDER BY h.adopted_at DESC, h.id DESC
            """, userId);

        List<Map<String, Object>> currentBirds = new ArrayList<>();
        List<Map<String, Object>> history = new ArrayList<>();
        for (var row : bindings) {
            String charId = (String) row.get("character_id");
            String brandName = charId != null && chars.containsKey(charId)
                ? (String) chars.get(charId).get("name")
                : (String) row.get("type_name");
            Instant releasedAt = toInstant(row.get("released_at"));
            boolean active = releasedAt == null;

            Map<String, Object> record = new LinkedHashMap<>();
            record.put("bindingId", row.get("binding_id"));
            record.put("birdId", row.get("bird_id"));
            record.put("birdCode", row.get("bird_code"));
            record.put("nickname", row.get("nickname"));
            record.put("brandName", brandName);
            record.put("typeName", row.get("type_name"));
            record.put("cityName", row.get("city_name"));
            record.put("entityActive", Boolean.TRUE.equals(row.get("entity_active")));
            record.put("adoptedAt", toInstant(row.get("adopted_at")));
            record.put("releasedAt", releasedAt);
            record.put("restored", Boolean.TRUE.equals(row.get("restored")));
            record.put("status", active ? "ACTIVE" : "RELEASED");

            history.add(record);
            if (active) currentBirds.add(record);
        }

        Map<String, Object> user = new LinkedHashMap<>();
        user.put("userId", userId);
        user.put("wechatSource", src);
        user.put("wechatSourceLabel", sourceLabel(src));
        user.put("createdAt", toInstant(u.get("created_at")));
        user.put("activeBirdCount", currentBirds.size());
        user.put("historyCount", history.size());

        return Map.of(
            "user", user,
            "currentBirds", currentBirds,
            "history", history
        );
    }

    public Map<String, Object> listBirds(String rawQuery, String statusFilter, int page, int size) {
        return listBirds(rawQuery, "", statusFilter, page, size);
    }

    public Map<String, Object> listBirds(String rawQuery, String userIdFilter, String statusFilter, int page, int size) {
        access.require("adoption:read");
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String extracted = extractBirdCode(rawQuery);
        String normUserId = userIdFilter == null ? "" : userIdFilter.strip();
        String normStatus = statusFilter == null ? "" : statusFilter.strip().toUpperCase(Locale.ROOT);
        var chars = publishedCharacters();

        Set<String> userBirdIds = null;
        if (!normUserId.isEmpty()) {
            userBirdIds = new HashSet<>();
            for (var row : db.queryForList("SELECT DISTINCT bird_id FROM bird_binding_history WHERE user_id = ?", normUserId)) {
                String bid = (String) row.get("bird_id");
                if (bid != null) userBirdIds.add(bid);
            }
        }

        var birds = db.queryForList("""
            SELECT b.id AS bird_id, b.bird_code, b.type_name, b.city_code, b.city_name, b.skin_name, b.batch_no, b.active,
                   ce.character_id,
                   ab.id AS active_binding_id, ab.user_id AS active_user_id, ab.nickname AS active_nickname, ah.adopted_at AS active_adopted_at,
                   au.wx_appid AS active_wx_appid, au.wx_openid AS active_wx_openid,
                   (SELECT COUNT(*) FROM bird_binding_history h WHERE h.bird_id = b.id) AS history_count
            FROM bird b
            LEFT JOIN content_entity ce ON ce.bird_id = b.id
            LEFT JOIN bird_binding ab ON ab.active_bird_id = b.id
            LEFT JOIN bird_binding_history ah ON ah.binding_id=ab.id AND ah.released_at IS NULL
            LEFT JOIN app_user au ON au.id = ab.user_id
            ORDER BY b.created_at DESC, b.id DESC
            """);

        List<Map<String, Object>> filtered = new ArrayList<>();
        for (var r : birds) {
            String birdCode = (String) r.get("bird_code");
            String birdId = (String) r.get("bird_id");
            if (userBirdIds != null && !userBirdIds.contains(birdId)) continue;
            if (!extracted.isEmpty()) {
                boolean matchCode = birdCode != null && birdCode.equalsIgnoreCase(extracted);
                boolean matchId = birdId != null && birdId.equalsIgnoreCase(extracted);
                if (!matchCode && !matchId) continue;
            }
            var summary = buildBirdSummary(r, chars);
            Map<?, ?> ownership = (Map<?, ?>) summary.get("ownership");
            String st = (String) ownership.get("status");
            boolean entityActive = Boolean.TRUE.equals(((Map<?, ?>) summary.get("entity")).get("active"));

            if ("ADOPTED".equals(normStatus) && !"ADOPTED".equals(st)) continue;
            if ("AVAILABLE".equals(normStatus) && !"AVAILABLE".equals(st)) continue;
            if ("INACTIVE".equals(normStatus) && entityActive) continue;

            filtered.add(summary);
        }

        int total = filtered.size();
        int from = Math.min((safePage - 1) * safeSize, total);
        int to = Math.min(from + safeSize, total);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", filtered.subList(from, to));
        result.put("total", total);
        result.put("page", safePage);
        result.put("size", safeSize);
        result.put("extractedCode", extracted);
        return result;
    }

    public Map<String, Object> birdDetail(String codeOrId) {
        access.require("adoption:read");
        String extracted = extractBirdCode(codeOrId);
        if (extracted.isEmpty()) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_BIRD_CODE", "请输入完整编码");
        }
        var rows = db.queryForList("""
            SELECT b.id AS bird_id, b.bird_code, b.type_name, b.city_code, b.city_name, b.skin_name, b.batch_no, b.active,
                   ce.character_id,
                   ab.id AS active_binding_id, ab.user_id AS active_user_id, ab.nickname AS active_nickname, ah.adopted_at AS active_adopted_at,
                   au.wx_appid AS active_wx_appid, au.wx_openid AS active_wx_openid,
                   (SELECT COUNT(*) FROM bird_binding_history h WHERE h.bird_id = b.id) AS history_count
            FROM bird b
            LEFT JOIN content_entity ce ON ce.bird_id = b.id
            LEFT JOIN bird_binding ab ON ab.active_bird_id = b.id
            LEFT JOIN bird_binding_history ah ON ah.binding_id=ab.id AND ah.released_at IS NULL
            LEFT JOIN app_user au ON au.id = ab.user_id
            WHERE b.bird_code = ? OR b.id = ?
            LIMIT 1
            """, extracted, extracted);
        if (rows.isEmpty()) {
            throw new RegistrationService.Failure(HttpStatus.NOT_FOUND, "BIRD_NOT_FOUND", "未找到该编码对应的小鸟");
        }
        var chars = publishedCharacters();
        var summary = buildBirdSummary(rows.getFirst(), chars);
        String birdId = (String) rows.getFirst().get("bird_id");

        var historyRows = db.queryForList("""
            SELECT h.binding_id, h.user_id, COALESCE(current_binding.nickname, h.nickname) AS nickname, h.adopted_at, h.released_at, h.restored,
                   u.wx_appid, u.wx_openid
            FROM bird_binding_history h
            LEFT JOIN bird_binding current_binding ON current_binding.id=h.binding_id AND h.released_at IS NULL
            JOIN app_user u ON u.id = h.user_id
            WHERE h.bird_id = ?
            ORDER BY h.adopted_at DESC, h.id DESC
            """, birdId);

        List<Map<String, Object>> history = new ArrayList<>();
        for (var h : historyRows) {
            String src = sourceCode(h.get("wx_appid"), h.get("wx_openid"));
            Instant releasedAt = toInstant(h.get("released_at"));
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("bindingId", h.get("binding_id"));
            entry.put("userId", h.get("user_id"));
            entry.put("wechatSource", src);
            entry.put("wechatSourceLabel", sourceLabel(src));
            entry.put("nickname", h.get("nickname"));
            entry.put("adoptedAt", toInstant(h.get("adopted_at")));
            entry.put("releasedAt", releasedAt);
            entry.put("restored", Boolean.TRUE.equals(h.get("restored")));
            entry.put("status", releasedAt == null ? "ACTIVE" : "RELEASED");
            history.add(entry);
        }

        Map<String, Object> detail = new LinkedHashMap<>(summary);
        detail.put("history", history);
        return detail;
    }

    private Map<String, Object> buildBirdSummary(Map<String, Object> r, Map<String, Map<String, Object>> chars) {
        String charId = (String) r.get("character_id");
        Map<String, Object> role = charId != null ? chars.get(charId) : null;
        String brandName = role != null && !((String) role.get("name")).isEmpty()
            ? (String) role.get("name")
            : (String) r.get("type_name");
        boolean entityActive = Boolean.TRUE.equals(r.get("active"));
        String activeUserId = (String) r.get("active_user_id");
        int historyCount = ((Number) r.get("history_count")).intValue();

        Map<String, Object> entity = new LinkedHashMap<>();
        entity.put("birdId", r.get("bird_id"));
        entity.put("birdCode", r.get("bird_code"));
        entity.put("typeName", r.get("type_name"));
        entity.put("brandName", brandName);
        entity.put("characterId", charId);
        entity.put("cityCode", r.get("city_code"));
        entity.put("cityName", r.get("city_name"));
        entity.put("skinName", r.get("skin_name"));
        entity.put("batchNo", r.get("batch_no"));
        entity.put("active", entityActive);

        Map<String, Object> currentOwner = null;
        if (activeUserId != null) {
            String src = sourceCode(r.get("active_wx_appid"), r.get("active_wx_openid"));
            currentOwner = new LinkedHashMap<>();
            currentOwner.put("userId", activeUserId);
            currentOwner.put("wechatSource", src);
            currentOwner.put("wechatSourceLabel", sourceLabel(src));
            currentOwner.put("bindingId", r.get("active_binding_id"));
            currentOwner.put("nickname", r.get("active_nickname"));
            currentOwner.put("adoptedAt", toInstant(r.get("active_adopted_at")));
        }

        boolean roleClosed = role != null && !Boolean.TRUE.equals(role.get("adoptionEnabled"));
        String status;
        boolean canAdopt;
        String reason = "";
        if (currentOwner != null) {
            status = "ADOPTED";
            canAdopt = false;
            reason = entityActive ? "当前已有主人" : "已有主人（实体已停用，不开放新领养）";
        } else if (!entityActive) {
            status = "UNAVAILABLE";
            canAdopt = false;
            reason = "实体已停用，不开放新领养";
        } else if (roleClosed) {
            status = "UNAVAILABLE";
            canAdopt = false;
            reason = "对应角色暂不开放新领养";
        } else {
            status = "AVAILABLE";
            canAdopt = true;
            reason = historyCount > 0 ? "曾领养过，当前可重新领养" : "首次出厂，当前可领养";
        }

        Map<String, Object> ownership = new LinkedHashMap<>();
        ownership.put("status", status);
        ownership.put("canAdopt", canAdopt);
        ownership.put("reason", reason);
        ownership.put("everAdopted", historyCount > 0);
        ownership.put("historyCount", historyCount);
        ownership.put("currentOwner", currentOwner);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("entity", entity);
        summary.put("ownership", ownership);
        return summary;
    }
}
