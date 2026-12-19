package com.yanji;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Operational queries and managed issuance tasks for consumer users and physical birdCode ownership/history.
 * Read endpoints are guarded by adoption:read; write/export endpoints are guarded by adoption:manage.
 * Never exposes raw OpenID, phone numbers, or diary text.
 */
@Service
public class AdminAdoptionService {
    private static final String OFFICIAL_APPID = "wx7e9b75e352f0ef30";
    private static final String TEST_APPID = "wx4f4b2df4a761b88d";
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter BATCH_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter EXPORT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(BEIJING);
    private static final Pattern BIRD_CODE_PARAM = Pattern.compile("(?:[?&#]|^)birdCode=([^&#\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CODE_PATTERN = Pattern.compile("[A-Z]{2,4}-[A-Z0-9]{2,8}-[A-Za-z0-9]{6,24}");
    private static final Pattern IP_CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9]{1,7}$");
    private static final Pattern CITY_CODE_PATTERN = Pattern.compile("^(?:[A-Z]{2}-)?[A-Z]{2,3}$");
    private static final Pattern BATCH_NO_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,48}$");
    private static final String DEFAULT_IMAGE_PATH = "/miniprogram/assets/bird_calm.png";

    public record ExportFile(String filename, byte[] content) {}

    private final JdbcTemplate db;
    private final AdminAccess access;
    private final ObjectMapper json;
    private final BirdSnowflake snowflake;
    private final RegistrationService registration;
    private final ContentService content;
    private final TransactionTemplate tx;
    private final String nfcPublicBaseUrl;

    public AdminAdoptionService(
            JdbcTemplate db,
            AdminAccess access,
            ObjectMapper json,
            BirdSnowflake snowflake,
            RegistrationService registration,
            ContentService content,
            PlatformTransactionManager txManager,
            @Value("${app.nfc.public-base-url:https://bird.xinchengip.com}") String nfcPublicBaseUrl) {
        this.db = db;
        this.access = access;
        this.json = json;
        this.snowflake = snowflake;
        this.registration = registration;
        this.content = content;
        this.tx = new TransactionTemplate(txManager);
        String trimmedBase = nfcPublicBaseUrl == null ? "" : nfcPublicBaseUrl.strip();
        while (trimmedBase.endsWith("/")) {
            trimmedBase = trimmedBase.substring(0, trimmedBase.length() - 1);
        }
        this.nfcPublicBaseUrl = trimmedBase.isEmpty() ? "https://bird.xinchengip.com" : trimmedBase;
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

    String buildNfcUrl(String birdCode) {
        if (birdCode == null || birdCode.isBlank()) return "";
        return nfcPublicBaseUrl + "/register.html?birdCode=" + birdCode;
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
            case "OFFICIAL" -> "主体小程序";
            case "TEST" -> "独立测试号";
            case "OTHER" -> "其他微信端";
            default -> "账号密码";
        };
    }

    private static String normalizeEnvVersion(Object raw) {
        if (raw == null) return "";
        String v = raw.toString().strip().toLowerCase(Locale.ROOT);
        return Set.of("develop", "trial", "release").contains(v) ? v : "";
    }

    private static String envVersionLabel(String env) {
        return switch (env) {
            case "develop" -> "开发版";
            case "trial" -> "体验版";
            case "release" -> "正式版";
            default -> "未记录";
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
        Map<String, Map<String, Object>> map = new LinkedHashMap<>();
        if (pubs.isEmpty() || pubs.getFirst() == null) return map;
        try {
            JsonNode root = json.readTree(pubs.getFirst());
            for (JsonNode c : root.path("characters")) {
                String id = c.path("id").asText("");
                if (!id.isEmpty()) {
                    JsonNode brand = c.path("brand");
                    Map<String, Object> info = new LinkedHashMap<>();
                    info.put("id", id);
                    info.put("name", c.path("name").asText(""));
                    info.put("code", c.path("code").asText(""));
                    info.put("cityName", brand.path("cityName").asText(""));
                    info.put("cityCode", brand.path("cityCode").asText(""));
                    info.put("adoptionEnabled", c.path("adoptionEnabled").asBoolean(false));
                    map.put(id, info);
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    private String resolveCityCode(String cityName, String rawCityCode) {
        String mapped = BrandCityCodes.code(cityName);
        if (mapped != null && CITY_CODE_PATTERN.matcher(mapped).matches()) {
            return mapped;
        }
        if (rawCityCode != null) {
            String upper = rawCityCode.strip().toUpperCase(Locale.ROOT);
            if (CITY_CODE_PATTERN.matcher(upper).matches()) {
                return upper;
            }
        }
        return "HZ";
    }

    private String resolveCityName(String cityName, String resolvedCityCode) {
        String clean = BrandCityCodes.name(cityName);
        if (!clean.isEmpty()) return clean;
        var rows = db.queryForList("SELECT name FROM bird_city_code WHERE code=?", String.class, resolvedCityCode);
        return rows.isEmpty() ? "杭州" : rows.getFirst();
    }

    private String suggestIpCode(String name, String characterCode, String resolvedCityCode, Map<String, String> knownByName) {
        if (name != null) {
            String exact = knownByName.get(name.strip());
            if (exact != null && IP_CODE_PATTERN.matcher(exact).matches()) {
                return exact;
            }
        }
        if (characterCode != null && !characterCode.isBlank()) {
            String upper = characterCode.strip().toUpperCase(Locale.ROOT);
            if (resolvedCityCode != null && !resolvedCityCode.isEmpty() && upper.startsWith(resolvedCityCode + "-")) {
                upper = upper.substring(resolvedCityCode.length() + 1);
            }
            if (upper.contains("-")) {
                upper = upper.substring(upper.lastIndexOf('-') + 1);
            }
            if (IP_CODE_PATTERN.matcher(upper).matches() && (resolvedCityCode.length() + 1 + upper.length() + 1 + 18) <= 32) {
                return upper;
            }
        }
        return "";
    }

    private Map<String, String> knownIpCodesByName() {
        Map<String, String> map = new HashMap<>();
        for (var r : db.queryForList("SELECT code, name FROM bird_ip_code")) {
            String code = (String) r.get("code");
            String name = (String) r.get("name");
            if (code != null && name != null) {
                map.put(name.strip(), code.strip().toUpperCase(Locale.ROOT));
            }
        }
        return map;
    }

    public Map<String, Object> brandOptions() {
        access.require("adoption:read");
        var chars = publishedCharacters();
        var known = knownIpCodesByName();
        List<Map<String, Object>> items = new ArrayList<>();
        for (var entry : chars.entrySet()) {
            var c = entry.getValue();
            String name = (String) c.get("name");
            String code = (String) c.get("code");
            String rawCityName = (String) c.get("cityName");
            String rawCityCode = (String) c.get("cityCode");
            String cityCode = resolveCityCode(rawCityName, rawCityCode);
            String cityName = resolveCityName(rawCityName, cityCode);
            String suggestedIpCode = suggestIpCode(name, code, cityCode, known);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("characterId", entry.getKey());
            item.put("name", name);
            item.put("code", code);
            item.put("cityName", cityName);
            item.put("cityCode", cityCode);
            item.put("suggestedIpCode", suggestedIpCode);
            item.put("adoptionEnabled", Boolean.TRUE.equals(c.get("adoptionEnabled")));
            items.add(item);
        }
        return Map.of(
            "items", items,
            "nfcPublicBaseUrl", nfcPublicBaseUrl
        );
    }

    public Map<String, Object> listUsers(String userIdQuery, String sourceFilter, String hasBirdFilter, int page, int size) {
        return listUsers(userIdQuery, sourceFilter, hasBirdFilter, "", page, size);
    }

    public Map<String, Object> listUsers(String userIdQuery, String sourceFilter, String hasBirdFilter, String envFilter, int page, int size) {
        access.require("adoption:read");
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));

        var rows = db.queryForList("""
            SELECT u.id, u.wx_appid, u.wx_openid, u.last_env_version, u.created_at,
                   COUNT(CASE WHEN h.released_at IS NULL THEN h.id END) AS active_count,
                   COUNT(h.id) AS history_count,
                   MAX(h.adopted_at) AS last_adopted_at
            FROM app_user u
            LEFT JOIN bird_binding_history h ON h.user_id = u.id
            GROUP BY u.id, u.wx_appid, u.wx_openid, u.last_env_version, u.created_at
            ORDER BY CASE WHEN COUNT(h.id) > 0 THEN 0 ELSE 1 END,
                     MAX(h.adopted_at) DESC,
                     u.created_at DESC,
                     u.id DESC
            """);

        String trimmedId = userIdQuery == null ? "" : userIdQuery.strip();
        String normSource = sourceFilter == null ? "" : sourceFilter.strip().toUpperCase(Locale.ROOT);
        String normHasBird = hasBirdFilter == null ? "" : hasBirdFilter.strip().toLowerCase(Locale.ROOT);
        String normEnv = envFilter == null ? "" : envFilter.strip().toLowerCase(Locale.ROOT);

        List<Map<String, Object>> filtered = new ArrayList<>();
        for (var r : rows) {
            String uid = (String) r.get("id");
            String src = sourceCode(r.get("wx_appid"), r.get("wx_openid"));
            String env = normalizeEnvVersion(r.get("last_env_version"));
            int activeCount = ((Number) r.get("active_count")).intValue();
            int historyCount = ((Number) r.get("history_count")).intValue();

            if (!trimmedId.isEmpty() && !uid.equals(trimmedId)) continue;
            if (!normSource.isEmpty() && !"ALL".equals(normSource) && !normSource.equals(src)) continue;
            if ("true".equals(normHasBird) && activeCount <= 0) continue;
            if ("false".equals(normHasBird) && activeCount > 0) continue;
            if ("unknown".equals(normEnv) && !env.isEmpty()) continue;
            if (!normEnv.isEmpty() && !"all".equals(normEnv) && !"unknown".equals(normEnv) && !normEnv.equals(env)) continue;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("userId", uid);
            item.put("wechatSource", src);
            item.put("wechatSourceLabel", sourceLabel(src));
            item.put("envVersion", env);
            item.put("envVersionLabel", envVersionLabel(env));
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
        var users = db.queryForList("SELECT id, wx_appid, wx_openid, last_env_version, created_at FROM app_user WHERE id=?", userId);
        if (users.isEmpty()) {
            throw new RegistrationService.Failure(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "未找到该用户");
        }
        var u = users.getFirst();
        String src = sourceCode(u.get("wx_appid"), u.get("wx_openid"));
        String env = normalizeEnvVersion(u.get("last_env_version"));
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
        user.put("envVersion", env);
        user.put("envVersionLabel", envVersionLabel(env));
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
        return listBirds(rawQuery, "", statusFilter, "", "", "", page, size);
    }

    public Map<String, Object> listBirds(String rawQuery, String userIdFilter, String statusFilter, int page, int size) {
        return listBirds(rawQuery, userIdFilter, statusFilter, "", "", "", page, size);
    }

    public Map<String, Object> listBirds(
            String rawQuery,
            String userIdFilter,
            String statusFilter,
            String taskIdFilter,
            String characterIdFilter,
            String batchNoFilter,
            int page,
            int size) {
        access.require("adoption:read");
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String extracted = extractBirdCode(rawQuery);
        String normUserId = userIdFilter == null ? "" : userIdFilter.strip();
        String normStatus = statusFilter == null ? "" : statusFilter.strip().toUpperCase(Locale.ROOT);
        String normTaskId = taskIdFilter == null ? "" : taskIdFilter.strip();
        String normCharId = characterIdFilter == null ? "" : characterIdFilter.strip();
        String normBatchNo = batchNoFilter == null ? "" : batchNoFilter.strip();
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
            SELECT b.id AS bird_id, b.bird_code, b.type_name, b.city_code, b.city_name, b.skin_name, b.batch_no, b.active, b.task_id, b.created_at,
                   t.task_name,
                   ce.character_id,
                   ab.id AS active_binding_id, ab.user_id AS active_user_id, ab.nickname AS active_nickname, ah.adopted_at AS active_adopted_at,
                   au.wx_appid AS active_wx_appid, au.wx_openid AS active_wx_openid,
                   (SELECT COUNT(*) FROM bird_binding_history h WHERE h.bird_id = b.id) AS history_count
            FROM bird b
            LEFT JOIN adoption_code_task t ON t.id = b.task_id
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
            String taskId = (String) r.get("task_id");
            String charId = (String) r.get("character_id");
            String batchNo = (String) r.get("batch_no");
            if (userBirdIds != null && !userBirdIds.contains(birdId)) continue;
            if (!normTaskId.isEmpty() && !normTaskId.equals(taskId)) continue;
            if (!normCharId.isEmpty() && !normCharId.equals(charId)) continue;
            if (!normBatchNo.isEmpty() && (batchNo == null || !batchNo.equalsIgnoreCase(normBatchNo))) continue;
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
            SELECT b.id AS bird_id, b.bird_code, b.type_name, b.city_code, b.city_name, b.skin_name, b.batch_no, b.active, b.task_id, b.created_at,
                   t.task_name,
                   ce.character_id,
                   ab.id AS active_binding_id, ab.user_id AS active_user_id, ab.nickname AS active_nickname, ah.adopted_at AS active_adopted_at,
                   au.wx_appid AS active_wx_appid, au.wx_openid AS active_wx_openid,
                   (SELECT COUNT(*) FROM bird_binding_history h WHERE h.bird_id = b.id) AS history_count
            FROM bird b
            LEFT JOIN adoption_code_task t ON t.id = b.task_id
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

    public Map<String, Object> setBirdStatus(String codeOrId, boolean active) {
        var actor = access.require("adoption:manage");
        String extracted = extractBirdCode(codeOrId);
        if (extracted.isEmpty()) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_BIRD_CODE", "请输入完整编码");
        }
        var rows = db.queryForList("SELECT id, bird_code, task_id FROM bird WHERE bird_code = ? OR id = ? LIMIT 1", extracted, extracted);
        if (rows.isEmpty()) {
            throw new RegistrationService.Failure(HttpStatus.NOT_FOUND, "BIRD_NOT_FOUND", "未找到该编码对应的小鸟");
        }
        String birdId = (String) rows.getFirst().get("id");
        String birdCode = (String) rows.getFirst().get("bird_code");
        String taskId = (String) rows.getFirst().get("task_id");
        tx.executeWithoutResult(status -> {
            db.update("UPDATE bird SET active = ? WHERE id = ?", active, birdId);
            if (taskId != null && !taskId.isBlank()) {
                db.update("UPDATE adoption_code_task SET updated_at = ? WHERE id = ?", Timestamp.from(Instant.now()), taskId);
            }
            content.audit(actor, "ADOPTION_BIRD_STATUS", (birdCode != null ? birdCode : birdId) + ":" + (active ? "ACTIVE" : "INACTIVE"));
        });
        return birdDetail(birdCode != null ? birdCode : birdId);
    }

    public Map<String, Object> listTasks(String query, String characterId, String statusFilter, int page, int size) {
        access.require("adoption:read");
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String needle = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        String normCharId = characterId == null ? "" : characterId.strip();
        String normStatus = statusFilter == null ? "" : statusFilter.strip().toUpperCase(Locale.ROOT);

        var rows = db.queryForList("""
            SELECT t.id, t.task_name, t.batch_no, t.character_id, t.brand_name, t.ip_code, t.code_city, t.city_name,
                   t.total_count, t.initial_active, t.remark, t.created_by, t.created_by_name,
                   t.export_count, t.last_exported_at, t.created_at, t.updated_at,
                   COUNT(b.id) AS actual_count,
                   SUM(CASE WHEN b.active = TRUE THEN 1 ELSE 0 END) AS active_count,
                   SUM(CASE WHEN b.active = FALSE THEN 1 ELSE 0 END) AS inactive_count,
                   SUM(CASE WHEN ab.id IS NOT NULL THEN 1 ELSE 0 END) AS adopted_count,
                   SUM(CASE WHEN b.active = TRUE AND ab.id IS NULL THEN 1 ELSE 0 END) AS available_count
            FROM adoption_code_task t
            LEFT JOIN bird b ON b.task_id = t.id
            LEFT JOIN bird_binding ab ON ab.active_bird_id = b.id
            GROUP BY t.id, t.task_name, t.batch_no, t.character_id, t.brand_name, t.ip_code, t.code_city, t.city_name,
                     t.total_count, t.initial_active, t.remark, t.created_by, t.created_by_name,
                     t.export_count, t.last_exported_at, t.created_at, t.updated_at
            ORDER BY t.created_at DESC, t.id DESC
            """);

        var chars = publishedCharacters();
        List<Map<String, Object>> filtered = new ArrayList<>();
        for (var r : rows) {
            String cid = (String) r.get("character_id");
            String tname = Objects.toString(r.get("task_name"), "");
            String bno = Objects.toString(r.get("batch_no"), "");
            String bname = cid != null && chars.containsKey(cid)
                ? (String) chars.get(cid).get("name")
                : Objects.toString(r.get("brand_name"), "");
            if (!normCharId.isEmpty() && !normCharId.equals(cid)) continue;
            if (!needle.isEmpty()
                && !tname.toLowerCase(Locale.ROOT).contains(needle)
                && !bno.toLowerCase(Locale.ROOT).contains(needle)
                && !bname.toLowerCase(Locale.ROOT).contains(needle)) {
                continue;
            }
            Map<String, Object> item = buildTaskSummary(r, chars);
            String st = (String) item.get("status");
            if (!normStatus.isEmpty() && !"ALL".equals(normStatus) && !normStatus.equals(st)) continue;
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

    public Map<String, Object> taskDetail(String taskId) {
        access.require("adoption:read");
        return loadTaskSummary(taskId);
    }

    private Map<String, Object> loadTaskSummary(String taskId) {
        var rows = db.queryForList("""
            SELECT t.id, t.task_name, t.batch_no, t.character_id, t.brand_name, t.ip_code, t.code_city, t.city_name,
                   t.total_count, t.initial_active, t.remark, t.created_by, t.created_by_name,
                   t.export_count, t.last_exported_at, t.created_at, t.updated_at,
                   COUNT(b.id) AS actual_count,
                   SUM(CASE WHEN b.active = TRUE THEN 1 ELSE 0 END) AS active_count,
                   SUM(CASE WHEN b.active = FALSE THEN 1 ELSE 0 END) AS inactive_count,
                   SUM(CASE WHEN ab.id IS NOT NULL THEN 1 ELSE 0 END) AS adopted_count,
                   SUM(CASE WHEN b.active = TRUE AND ab.id IS NULL THEN 1 ELSE 0 END) AS available_count
            FROM adoption_code_task t
            LEFT JOIN bird b ON b.task_id = t.id
            LEFT JOIN bird_binding ab ON ab.active_bird_id = b.id
            WHERE t.id = ?
            GROUP BY t.id, t.task_name, t.batch_no, t.character_id, t.brand_name, t.ip_code, t.code_city, t.city_name,
                     t.total_count, t.initial_active, t.remark, t.created_by, t.created_by_name,
                     t.export_count, t.last_exported_at, t.created_at, t.updated_at
            """, taskId);
        if (rows.isEmpty()) {
            throw new RegistrationService.Failure(HttpStatus.NOT_FOUND, "TASK_NOT_FOUND", "未找到该发码任务");
        }
        return buildTaskSummary(rows.getFirst(), publishedCharacters());
    }

    private Map<String, Object> buildTaskSummary(Map<String, Object> r, Map<String, Map<String, Object>> chars) {
        String cid = (String) r.get("character_id");
        Map<String, Object> role = cid != null ? chars.get(cid) : null;
        String brandName = role != null && !Objects.toString(role.get("name"), "").isEmpty()
            ? (String) role.get("name")
            : Objects.toString(r.get("brand_name"), "");
        int actualCount = numberVal(r.get("actual_count"));
        int activeCount = numberVal(r.get("active_count"));
        int inactiveCount = numberVal(r.get("inactive_count"));
        int adoptedCount = numberVal(r.get("adopted_count"));
        int availableCount = numberVal(r.get("available_count"));

        String status;
        if (actualCount > 0 && activeCount == actualCount) {
            status = "ACTIVE";
        } else if (activeCount == 0) {
            status = "INACTIVE";
        } else {
            status = "PARTIAL";
        }

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("taskId", r.get("id"));
        item.put("taskName", r.get("task_name"));
        item.put("batchNo", r.get("batch_no"));
        item.put("characterId", cid);
        item.put("brandName", brandName);
        item.put("ipCode", r.get("ip_code"));
        item.put("codeCity", r.get("code_city"));
        item.put("cityName", r.get("city_name"));
        item.put("totalCount", actualCount > 0 ? actualCount : numberVal(r.get("total_count")));
        item.put("activeCount", activeCount);
        item.put("inactiveCount", inactiveCount);
        item.put("adoptedCount", adoptedCount);
        item.put("availableCount", availableCount);
        item.put("initialActive", Boolean.TRUE.equals(r.get("initial_active")));
        item.put("status", status);
        item.put("roleAdoptionEnabled", role == null || Boolean.TRUE.equals(role.get("adoptionEnabled")));
        item.put("remark", Objects.toString(r.get("remark"), ""));
        item.put("createdBy", r.get("created_by"));
        item.put("createdByName", Objects.toString(r.get("created_by_name"), ""));
        item.put("exportCount", numberVal(r.get("export_count")));
        item.put("lastExportedAt", toInstant(r.get("last_exported_at")));
        item.put("createdAt", toInstant(r.get("created_at")));
        item.put("updatedAt", toInstant(r.get("updated_at")));
        return item;
    }

    private static int numberVal(Object raw) {
        return raw instanceof Number n ? n.intValue() : 0;
    }

    public Map<String, Object> createTask(
            String taskName,
            String characterId,
            int count,
            String requestedBatchNo,
            String requestedIpCode,
            Boolean initialActiveOpt,
            String remark) {
        var actor = access.require("adoption:manage");
        String cleanName = taskName == null ? "" : taskName.strip();
        if (cleanName.isEmpty() || cleanName.length() > 80) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_TASK_NAME", "请输入 1～80 字的任务名称");
        }
        String cleanCharId = characterId == null ? "" : characterId.strip();
        var chars = publishedCharacters();
        var role = chars.get(cleanCharId);
        if (role == null) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "CHARACTER_NOT_PUBLISHED", "所选品牌 IP 尚未发布，请先在「品牌 IP 管理」发布后再发码");
        }
        if (count < 1 || count > 10000) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_COUNT", "单次发码数量须在 1～10000 之间");
        }
        String cleanRemark = remark == null ? "" : remark.strip();
        if (cleanRemark.length() > 500) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_REMARK", "备注不能超过 500 字");
        }

        String brandName = Objects.toString(role.get("name"), "");
        String rawCityName = Objects.toString(role.get("cityName"), "");
        String rawCityCode = Objects.toString(role.get("cityCode"), "");
        String codeCity = resolveCityCode(rawCityName, rawCityCode);
        String cityName = resolveCityName(rawCityName, codeCity);

        String ipCode = requestedIpCode == null ? "" : requestedIpCode.strip().toUpperCase(Locale.ROOT);
        if (ipCode.isEmpty()) {
            ipCode = suggestIpCode(brandName, Objects.toString(role.get("code"), ""), codeCity, knownIpCodesByName());
        }
        if (!IP_CODE_PATTERN.matcher(ipCode).matches()) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_IP_CODE", "IP 短码须为 2～8 位大写字母或数字（首位为字母），例如 GH");
        }

        String batchNo = requestedBatchNo == null ? "" : requestedBatchNo.strip();
        if (batchNo.isEmpty()) {
            batchNo = generateDefaultBatchNo(ipCode);
        }
        if (!BATCH_NO_PATTERN.matcher(batchNo).matches()) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_BATCH_NO", "批次号仅支持字母、数字、下划线和连字符，长度不超过 48 位");
        }
        if (numberVal(db.queryForObject("SELECT COUNT(*) FROM adoption_code_task WHERE batch_no = ?", Integer.class, batchNo)) > 0) {
            throw new RegistrationService.Failure(HttpStatus.CONFLICT, "BATCH_NO_EXISTS", "该批次号已存在，请更换批次号后重试");
        }

        // Pre-validate final code length using snowflake allocation outside the main write transaction.
        List<String> seqIds = snowflake.nextIds(count);
        String firstCode = codeCity + "-" + ipCode + "-" + seqIds.getFirst();
        String lastCode = codeCity + "-" + ipCode + "-" + seqIds.getLast();
        BirdCodes.validate(firstCode);
        BirdCodes.validate(lastCode);

        boolean initialActive = initialActiveOpt == null || initialActiveOpt;
        String taskId = registration.randomKey(16);
        String finalIpCode = ipCode;
        String finalBatchNo = batchNo;
        String typeId = "ip_" + finalIpCode.toLowerCase(Locale.ROOT);
        String cityKey = codeCity.toLowerCase(Locale.ROOT);
        Instant now = Instant.now();
        Timestamp nowTs = Timestamp.from(now);

        tx.executeWithoutResult(status -> {
            ensureCityCodeRow(codeCity, cityKey, cityName);
            ensureIpCodeRow(finalIpCode, brandName);

            db.update("""
                INSERT INTO adoption_code_task
                  (id, task_name, batch_no, character_id, brand_name, ip_code, code_city, city_name,
                   total_count, initial_active, remark, created_by, created_by_name, export_count, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
                """,
                taskId, cleanName, finalBatchNo, cleanCharId, brandName, finalIpCode, codeCity, cityName,
                count, initialActive, cleanRemark, actor.id(), actor.username(), nowTs, nowTs);

            List<String[]> batchRows = new ArrayList<>(count);
            for (String seq : seqIds) {
                String birdId = registration.randomKey(16);
                String birdCode = codeCity + "-" + finalIpCode + "-" + seq;
                String claimHash = RegistrationService.digest(registration.randomKey(32));
                batchRows.add(new String[]{birdId, birdCode, claimHash});
            }

            int chunkSize = 500;
            for (int start = 0; start < batchRows.size(); start += chunkSize) {
                List<String[]> chunk = batchRows.subList(start, Math.min(start + chunkSize, batchRows.size()));
                db.batchUpdate("""
                    INSERT INTO bird
                      (id, type_id, name, claim_hash, created_at, city_code, city_name, type_name,
                       skin_id, skin_name, batch_no, bird_code, ip_code, code_city, image_path, active, task_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(PreparedStatement ps, int i) throws SQLException {
                        String[] row = chunk.get(i);
                        ps.setString(1, row[0]);
                        ps.setString(2, typeId);
                        ps.setString(3, brandName);
                        ps.setString(4, row[2]);
                        ps.setTimestamp(5, nowTs);
                        ps.setString(6, cityKey);
                        ps.setString(7, cityName);
                        ps.setString(8, brandName);
                        ps.setString(9, "default");
                        ps.setString(10, "默认款");
                        ps.setString(11, finalBatchNo);
                        ps.setString(12, row[1]);
                        ps.setString(13, finalIpCode);
                        ps.setString(14, codeCity);
                        ps.setString(15, DEFAULT_IMAGE_PATH);
                        ps.setBoolean(16, initialActive);
                        ps.setString(17, taskId);
                    }

                    @Override
                    public int getBatchSize() {
                        return chunk.size();
                    }
                });

                db.batchUpdate("INSERT INTO content_entity(bird_id, character_id) VALUES (?, ?)", new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(PreparedStatement ps, int i) throws SQLException {
                        ps.setString(1, chunk.get(i)[0]);
                        ps.setString(2, cleanCharId);
                    }

                    @Override
                    public int getBatchSize() {
                        return chunk.size();
                    }
                });
            }

            content.audit(actor, "ADOPTION_TASK_CREATE", taskId + ":" + finalBatchNo + ":" + count);
        });

        return loadTaskSummary(taskId);
    }

    private String generateDefaultBatchNo(String ipCode) {
        String datePart = LocalDate.now(BEIJING).format(BATCH_DATE);
        String prefix = ipCode + "-" + datePart + "-";
        var existing = db.queryForList("SELECT batch_no FROM adoption_code_task WHERE batch_no LIKE ?", String.class, prefix + "%");
        int maxSeq = 0;
        for (String b : existing) {
            if (b != null && b.startsWith(prefix)) {
                try {
                    int n = Integer.parseInt(b.substring(prefix.length()));
                    if (n > maxSeq) maxSeq = n;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return String.format("%s%02d", prefix, maxSeq + 1);
    }

    private void ensureCityCodeRow(String codeCity, String cityKey, String cityName) {
        if (numberVal(db.queryForObject("SELECT COUNT(*) FROM bird_city_code WHERE code = ?", Integer.class, codeCity)) > 0) {
            return;
        }
        String uniqueKey = cityKey;
        if (numberVal(db.queryForObject("SELECT COUNT(*) FROM bird_city_code WHERE city_key = ?", Integer.class, uniqueKey)) > 0) {
            uniqueKey = cityKey + "_" + registration.randomKey(4);
        }
        db.update("INSERT INTO bird_city_code(code, city_key, name) VALUES (?, ?, ?)", codeCity, uniqueKey, cityName);
    }

    private void ensureIpCodeRow(String ipCode, String brandName) {
        var existing = db.queryForList("SELECT enabled FROM bird_ip_code WHERE code = ?", ipCode);
        if (existing.isEmpty()) {
            String safeName = brandName.length() > 48 ? brandName.substring(0, 48) : brandName;
            db.update("INSERT INTO bird_ip_code(code, name, enabled) VALUES (?, ?, TRUE)", ipCode, safeName);
        } else if (!Boolean.TRUE.equals(existing.getFirst().get("enabled"))) {
            db.update("UPDATE bird_ip_code SET enabled = TRUE WHERE code = ?", ipCode);
        }
    }

    public Map<String, Object> updateTask(String taskId, String taskName, String remark) {
        var actor = access.require("adoption:manage");
        String cleanName = taskName == null ? "" : taskName.strip();
        if (cleanName.isEmpty() || cleanName.length() > 80) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_TASK_NAME", "请输入 1～80 字的任务名称");
        }
        String cleanRemark = remark == null ? "" : remark.strip();
        if (cleanRemark.length() > 500) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_REMARK", "备注不能超过 500 字");
        }
        int updated = db.update(
            "UPDATE adoption_code_task SET task_name = ?, remark = ?, updated_at = ? WHERE id = ?",
            cleanName, cleanRemark, Timestamp.from(Instant.now()), taskId);
        if (updated == 0) {
            throw new RegistrationService.Failure(HttpStatus.NOT_FOUND, "TASK_NOT_FOUND", "未找到该发码任务");
        }
        content.audit(actor, "ADOPTION_TASK_UPDATE", taskId);
        return loadTaskSummary(taskId);
    }

    public Map<String, Object> setTaskStatus(String taskId, boolean active, boolean includeAdopted) {
        var actor = access.require("adoption:manage");
        if (numberVal(db.queryForObject("SELECT COUNT(*) FROM adoption_code_task WHERE id = ?", Integer.class, taskId)) == 0) {
            throw new RegistrationService.Failure(HttpStatus.NOT_FOUND, "TASK_NOT_FOUND", "未找到该发码任务");
        }
        int[] counts = tx.execute(status -> {
            int affected;
            int skippedAdopted = 0;
            if (active) {
                affected = db.update("UPDATE bird SET active = TRUE WHERE task_id = ? AND active = FALSE", taskId);
            } else if (includeAdopted) {
                affected = db.update("UPDATE bird SET active = FALSE WHERE task_id = ? AND active = TRUE", taskId);
            } else {
                skippedAdopted = numberVal(db.queryForObject("""
                    SELECT COUNT(*) FROM bird b
                    JOIN bird_binding ab ON ab.active_bird_id = b.id
                    WHERE b.task_id = ? AND b.active = TRUE
                    """, Integer.class, taskId));
                affected = db.update("""
                    UPDATE bird SET active = FALSE
                    WHERE task_id = ? AND active = TRUE
                      AND NOT EXISTS (SELECT 1 FROM bird_binding ab WHERE ab.active_bird_id = bird.id)
                    """, taskId);
            }
            db.update("UPDATE adoption_code_task SET updated_at = ? WHERE id = ?", Timestamp.from(Instant.now()), taskId);
            content.audit(actor, "ADOPTION_TASK_STATUS", taskId + ":" + (active ? "ACTIVE" : (includeAdopted ? "INACTIVE_ALL" : "INACTIVE_UNADOPTED")) + ":" + affected);
            return new int[]{affected, skippedAdopted};
        });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("task", loadTaskSummary(taskId));
        result.put("affectedCount", counts != null ? counts[0] : 0);
        result.put("skippedAdoptedCount", counts != null ? counts[1] : 0);
        return result;
    }

    public ExportFile exportTaskXlsx(String taskId, String scopeRaw) {
        var actor = access.require("adoption:manage");
        var task = loadTaskSummary(taskId);
        String scope = scopeRaw == null ? "ALL" : scopeRaw.strip().toUpperCase(Locale.ROOT);
        boolean availableOnly = "AVAILABLE".equals(scope);

        var rows = db.queryForList("""
            SELECT b.id AS bird_id, b.bird_code, b.type_name, b.city_name, b.batch_no, b.active, b.created_at,
                   ce.character_id,
                   ab.id AS active_binding_id,
                   (SELECT COUNT(*) FROM bird_binding_history h WHERE h.bird_id = b.id) AS history_count
            FROM bird b
            LEFT JOIN content_entity ce ON ce.bird_id = b.id
            LEFT JOIN bird_binding ab ON ab.active_bird_id = b.id
            WHERE b.task_id = ?
            ORDER BY b.created_at ASC, b.bird_code ASC
            """, taskId);

        var chars = publishedCharacters();
        String taskName = Objects.toString(task.get("taskName"), "");
        String batchNo = Objects.toString(task.get("batchNo"), "");

        List<String> headers = List.of(
            "序号", "领养码", "NFC领取链接", "品牌IP", "城市", "任务名称", "批次号", "实体状态", "归属状态", "创建时间"
        );
        int[] widths = new int[]{8, 30, 56, 16, 12, 26, 22, 12, 16, 22};

        List<List<String>> dataRows = new ArrayList<>();
        int index = 0;
        for (var r : rows) {
            boolean entityActive = Boolean.TRUE.equals(r.get("active"));
            boolean hasOwner = r.get("active_binding_id") != null;
            if (availableOnly && (!entityActive || hasOwner)) {
                continue;
            }
            index++;
            String birdCode = Objects.toString(r.get("bird_code"), "");
            String cid = (String) r.get("character_id");
            String brandName = cid != null && chars.containsKey(cid)
                ? Objects.toString(chars.get(cid).get("name"), "")
                : Objects.toString(r.get("type_name"), "");
            int historyCount = numberVal(r.get("history_count"));
            String ownershipLabel;
            if (hasOwner) {
                ownershipLabel = "已有主人";
            } else if (!entityActive) {
                ownershipLabel = "已停用";
            } else {
                ownershipLabel = historyCount > 0 ? "可重新领养" : "可领养";
            }
            Instant created = toInstant(r.get("created_at"));
            dataRows.add(List.of(
                Integer.toString(index),
                birdCode,
                buildNfcUrl(birdCode),
                brandName,
                Objects.toString(r.get("city_name"), ""),
                taskName,
                Objects.toString(r.get("batch_no"), batchNo),
                entityActive ? "已启用" : "已停用",
                ownershipLabel,
                created == null ? "" : EXPORT_TIME.format(created)
            ));
        }

        byte[] xlsx = SimpleXlsxWriter.write("领养码清单", headers, dataRows, widths);
        tx.executeWithoutResult(status -> {
            db.update(
                "UPDATE adoption_code_task SET export_count = export_count + 1, last_exported_at = ? WHERE id = ?",
                Timestamp.from(Instant.now()), taskId);
            content.audit(actor, "ADOPTION_TASK_EXPORT", taskId + ":" + scope + ":" + dataRows.size());
        });

        String safeBatch = batchNo.replaceAll("[^A-Za-z0-9_-]", "_");
        String suffix = availableOnly ? "_available" : "";
        String filename = "adoption_codes_" + (safeBatch.isEmpty() ? taskId : safeBatch) + suffix + ".xlsx";
        return new ExportFile(filename, xlsx);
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
        String birdCode = (String) r.get("bird_code");

        Map<String, Object> entity = new LinkedHashMap<>();
        entity.put("birdId", r.get("bird_id"));
        entity.put("birdCode", birdCode);
        entity.put("nfcUrl", buildNfcUrl(birdCode));
        entity.put("typeName", r.get("type_name"));
        entity.put("brandName", brandName);
        entity.put("characterId", charId);
        entity.put("cityCode", r.get("city_code"));
        entity.put("cityName", r.get("city_name"));
        entity.put("skinName", r.get("skin_name"));
        entity.put("batchNo", r.get("batch_no"));
        entity.put("taskId", r.get("task_id"));
        entity.put("taskName", r.get("task_name"));
        entity.put("active", entityActive);
        entity.put("createdAt", toInstant(r.get("created_at")));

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
