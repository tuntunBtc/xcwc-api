package com.yanji;

import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TravelSouvenirService {
    public static final int COMFORTABLE_STEP_THRESHOLD = 7000;
    public static final int CANNED_FOOD_COST_STEPS = 3000;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final List<String> HELP_TEMPLATES = List.of(
        "今天走了好远好远的路，肚子一直在咕咕叫……能不能给我寄一点补给呀？这样我就可以继续去旅行啦！",
        "一路省吃俭用风餐露宿，小包里的干粮快见底啦，主人能不能寄一罐爱心罐头救救急呀~"
    );

    private final JdbcTemplate db;
    private final RegistrationService users;
    private final AdminAccess access;
    private final ContentService content;
    private final Clock clock;

    public TravelSouvenirService(JdbcTemplate db, RegistrationService users, AdminAccess access, ContentService content, Clock clock) {
        this.db = db;
        this.users = users;
        this.access = access;
        this.content = content;
        this.clock = clock;
    }

    public record SouvenirInput(
        String code,
        String name,
        String tier,
        String cityName,
        String description,
        String imageUrl,
        Boolean enabled,
        Integer sortOrder
    ) {}

    public record CannedFoodRequest(String petId, int todaySteps) {}

    private RegistrationService.Failure fail(HttpStatus status, String code, String message) {
        return new RegistrationService.Failure(status, code, message);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.SECONDS);
    }

    private String todayBeijing(Instant at) {
        return at.atZone(ZONE).toLocalDate().toString();
    }

    private boolean boolVal(Object v) {
        return Boolean.TRUE.equals(v) || Integer.valueOf(1).equals(v);
    }

    private Map<String, Object> souvenirToMap(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", row.get("id"));
        out.put("code", row.get("code"));
        out.put("name", row.get("name"));
        out.put("tier", row.get("tier"));
        out.put("cityName", row.get("city_name") == null ? "" : row.get("city_name"));
        out.put("description", row.get("description") == null ? "" : row.get("description"));
        out.put("imageUrl", row.get("image_url") == null ? "" : row.get("image_url"));
        out.put("enabled", boolVal(row.get("enabled")));
        out.put("sortOrder", row.get("sort_order") == null ? 0 : ((Number) row.get("sort_order")).intValue());
        return out;
    }

    // ==================== 后台「特产管理」 ====================

    public Map<String, Object> adminListSouvenirs() {
        access.require("content:read");
        var rows = db.queryForList("SELECT * FROM travel_souvenir ORDER BY sort_order ASC, created_at ASC");
        List<Map<String, Object>> items = new ArrayList<>();
        for (var r : rows) items.add(souvenirToMap(r));
        return Map.of("items", items);
    }

    private void validateSouvenir(SouvenirInput input) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().trim().length() > 80) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_SOUVENIR_NAME", "请填写 1-80 字的特产名称");
        }
        String tier = input.tier() == null ? "" : input.tier().trim();
        if (!"specialty".equals(tier) && !"poor".equals(tier)) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_SOUVENIR_TIER", "类型必须是 specialty（正经特产）或 poor（穷游小物件）");
        }
        if (input.code() != null && !input.code().isBlank() && !input.code().trim().matches("[A-Za-z0-9_-]{2,64}")) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_SOUVENIR_CODE", "编码仅支持 2-64 位字母、数字、下划线或连字符");
        }
    }

    @Transactional
    public Map<String, Object> adminCreateSouvenir(SouvenirInput input) {
        var actor = access.require("content:edit");
        validateSouvenir(input);
        String id = UUID.randomUUID().toString().replace("-", "");
        String code = (input.code() == null || input.code().isBlank())
            ? ("SV_" + id.substring(0, 10).toUpperCase(Locale.ROOT))
            : input.code().trim().toUpperCase(Locale.ROOT);
        Integer dup = db.queryForObject("SELECT COUNT(*) FROM travel_souvenir WHERE code = ?", Integer.class, code);
        if (dup != null && dup > 0) {
            throw fail(HttpStatus.CONFLICT, "DUPLICATE_SOUVENIR_CODE", "特产编码已存在");
        }
        Timestamp ts = Timestamp.from(now());
        db.update(
            "INSERT INTO travel_souvenir(id, code, name, tier, city_name, description, image_url, enabled, sort_order, created_at, updated_at) " +
            "VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id,
            code,
            input.name().trim(),
            input.tier().trim(),
            input.cityName() == null ? "" : input.cityName().trim(),
            input.description() == null ? "" : input.description().trim(),
            input.imageUrl() == null ? "" : input.imageUrl().trim(),
            input.enabled() == null || input.enabled(),
            input.sortOrder() == null ? 100 : input.sortOrder(),
            ts,
            ts
        );
        content.audit(actor, "SOUVENIR_CREATE", id);
        return souvenirToMap(db.queryForMap("SELECT * FROM travel_souvenir WHERE id = ?", id));
    }

    @Transactional
    public Map<String, Object> adminUpdateSouvenir(String id, SouvenirInput input) {
        var actor = access.require("content:edit");
        validateSouvenir(input);
        int updated = db.update(
            "UPDATE travel_souvenir SET name=?, tier=?, city_name=?, description=?, image_url=?, enabled=?, sort_order=?, updated_at=? WHERE id=?",
            input.name().trim(),
            input.tier().trim(),
            input.cityName() == null ? "" : input.cityName().trim(),
            input.description() == null ? "" : input.description().trim(),
            input.imageUrl() == null ? "" : input.imageUrl().trim(),
            input.enabled() == null || input.enabled(),
            input.sortOrder() == null ? 100 : input.sortOrder(),
            Timestamp.from(now()),
            id
        );
        if (updated != 1) throw fail(HttpStatus.NOT_FOUND, "SOUVENIR_NOT_FOUND", "特产不存在");
        content.audit(actor, "SOUVENIR_UPDATE", id);
        return souvenirToMap(db.queryForMap("SELECT * FROM travel_souvenir WHERE id = ?", id));
    }

    @Transactional
    public void adminDeleteSouvenir(String id) {
        var actor = access.require("content:edit");
        Integer owned = db.queryForObject("SELECT COUNT(*) FROM user_souvenir WHERE souvenir_id = ?", Integer.class, id);
        if (owned != null && owned > 0) {
            int updated = db.update("UPDATE travel_souvenir SET enabled = FALSE, updated_at = ? WHERE id = ?", Timestamp.from(now()), id);
            if (updated != 1) throw fail(HttpStatus.NOT_FOUND, "SOUVENIR_NOT_FOUND", "特产不存在");
            content.audit(actor, "SOUVENIR_DISABLE", id);
            return;
        }
        int deleted = db.update("DELETE FROM travel_souvenir WHERE id = ?", id);
        if (deleted != 1) throw fail(HttpStatus.NOT_FOUND, "SOUVENIR_NOT_FOUND", "特产不存在");
        content.audit(actor, "SOUVENIR_DELETE", id);
    }

    // ==================== 小程序随机旅行 & 爱心罐头 & 特产 ====================

    public static int durationHoursForSteps(int steps) {
        if (steps >= 10000) return 120; // 5天
        if (steps >= 4000) return 48;   // 2天
        return 36;                      // 1.5天
    }

    public static String qualityForSteps(int steps) {
        return steps >= COMFORTABLE_STEP_THRESHOLD ? "COMFORTABLE" : "POOR";
    }

    private int stepsSpentToday(String userId, String date) {
        Integer spent = db.queryForObject(
            "SELECT COALESCE(SUM(steps_spent), 0) FROM user_step_spend WHERE user_id = ? AND business_date = ?",
            Integer.class, userId, date
        );
        return spent == null ? 0 : spent;
    }

    private String pickSouvenirId(String quality, String seed) {
        String tier = "COMFORTABLE".equals(quality) ? "specialty" : "poor";
        var ids = db.queryForList(
            "SELECT id FROM travel_souvenir WHERE tier = ? AND enabled = TRUE ORDER BY sort_order ASC, id ASC",
            String.class, tier
        );
        if (ids.isEmpty()) {
            ids = db.queryForList("SELECT id FROM travel_souvenir WHERE enabled = TRUE ORDER BY sort_order ASC, id ASC", String.class);
        }
        if (ids.isEmpty()) return null;
        int idx = Math.floorMod(seed.hashCode(), ids.size());
        return ids.get(idx);
    }

    private Map<String, Object> tripToMap(Map<String, Object> row) {
        if (row == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", row.get("id"));
        m.put("petId", row.get("pet_id"));
        m.put("status", row.get("status"));
        m.put("quality", row.get("quality"));
        m.put("departureSteps", ((Number) row.get("departure_steps")).intValue());
        m.put("durationHours", ((Number) row.get("duration_hours")).intValue());
        Timestamp dep = (Timestamp) row.get("departed_at");
        Timestamp ret = (Timestamp) row.get("return_at");
        Timestamp cannedAt = (Timestamp) row.get("canned_sent_at");
        m.put("departedAt", dep == null ? null : dep.toInstant().toString());
        m.put("returnAt", ret == null ? null : ret.toInstant().toString());
        m.put("helpTriggered", boolVal(row.get("help_triggered")));
        m.put("helpText", row.get("help_text") == null ? "" : row.get("help_text"));
        m.put("helpDate", row.get("help_date") == null ? "" : row.get("help_date"));
        m.put("cannedSent", boolVal(row.get("canned_sent")));
        m.put("cannedStepsSpent", ((Number) row.get("canned_steps_spent")).intValue());
        m.put("cannedSentAt", cannedAt == null ? null : cannedAt.toInstant().toString());
        m.put("souvenirId", row.get("souvenir_id"));
        return m;
    }

    @Transactional
    public Map<String, Object> travelStatus(String auth, String petId, int todaySteps, boolean allowAutoDepart) {
        String userId = users.userId(auth);
        String targetPet = (petId == null || petId.isBlank()) ? "default" : petId.trim();
        int safeSteps = Math.max(0, todaySteps);
        Instant at = now();
        String today = todayBeijing(at);

        var latestRows = db.queryForList(
            "SELECT * FROM pet_travel_trip WHERE user_id = ? AND pet_id = ? ORDER BY created_at DESC LIMIT 1 FOR UPDATE",
            userId, targetPet
        );
        Map<String, Object> latest = latestRows.isEmpty() ? null : latestRows.getFirst();

        // 修复旧版本在特产全部停用时留下的无礼物待领取行程。
        if (latest != null && "GIFT_READY".equals(latest.get("status")) && latest.get("souvenir_id") == null) {
            db.update("UPDATE pet_travel_trip SET status='COMPLETED', updated_at=? WHERE id=?",
                Timestamp.from(at), latest.get("id"));
            latest.put("status", "COMPLETED");
        }

        if (latest != null && "TRAVELING".equals(latest.get("status"))) {
            String tripId = (String) latest.get("id");
            Instant departedAt = ((Timestamp) latest.get("departed_at")).toInstant();
            Instant returnAt = ((Timestamp) latest.get("return_at")).toInstant();
            String quality = (String) latest.get("quality");
            boolean helpTriggered = boolVal(latest.get("help_triggered"));
            boolean cannedSent = boolVal(latest.get("canned_sent"));

            if (!at.isBefore(returnAt)) {
                // 旅行结束：归来并寄送礼物
                String souvenirId = pickSouvenirId(quality, tripId + ":" + today);
                db.update(
                    "UPDATE pet_travel_trip SET status = ?, souvenir_id = ?, updated_at = ? WHERE id = ?",
                    souvenirId == null ? "COMPLETED" : "GIFT_READY", souvenirId, Timestamp.from(at), tripId
                );
                if (souvenirId != null) {
                    String usId = UUID.randomUUID().toString().replace("-", "");
                    db.update(
                        "INSERT INTO user_souvenir(id, user_id, pet_id, trip_id, souvenir_id, status, obtained_date, created_at) " +
                        "VALUES(?, ?, ?, ?, ?, 'PENDING', ?, ?)",
                        usId, userId, targetPet, tripId, souvenirId, today, Timestamp.from(at)
                    );
                }
                latest = db.queryForMap("SELECT * FROM pet_travel_trip WHERE id = ?", tripId);
            } else if ("POOR".equals(quality) && !helpTriggered && !cannedSent) {
                // 非舒适旅行途中触发唯一 1 次求助日记（出发满 1 小时或超过行程 15% 后）
                long totalSecs = Math.max(1, Duration.between(departedAt, returnAt).getSeconds());
                long elapsedSecs = Duration.between(departedAt, at).getSeconds();
                if (elapsedSecs >= 3600 || elapsedSecs * 100 >= totalSecs * 15) {
                    String helpText = HELP_TEMPLATES.get(Math.floorMod(tripId.hashCode(), HELP_TEMPLATES.size()));
                    db.update(
                        "UPDATE pet_travel_trip SET help_triggered = TRUE, help_text = ?, help_date = ?, updated_at = ? WHERE id = ?",
                        helpText, today, Timestamp.from(at), tripId
                    );
                    latest = db.queryForMap("SELECT * FROM pet_travel_trip WHERE id = ?", tripId);
                }
            }
        } else if (allowAutoDepart && safeSteps > 0) {
            boolean canDepart = false;
            if (latest == null) {
                // 首次接入旅行系统时先保留在家，记录基准时间，1~3 天后再随机出门，避免首次打开即“出门旅行中”
                String anchorId = UUID.randomUUID().toString().replace("-", "");
                db.update(
                    "INSERT INTO pet_travel_trip(id, user_id, pet_id, status, quality, departure_steps, duration_hours, departed_at, return_at, created_at, updated_at) " +
                    "VALUES(?, ?, ?, 'COMPLETED', 'COMFORTABLE', ?, 0, ?, ?, ?, ?)",
                    anchorId, userId, targetPet, safeSteps,
                    Timestamp.from(at), Timestamp.from(at), Timestamp.from(at), Timestamp.from(at)
                );
                latest = db.queryForMap("SELECT * FROM pet_travel_trip WHERE id = ?", anchorId);
            } else if ("COMPLETED".equals(latest.get("status"))) {
                Instant lastReturn = ((Timestamp) latest.get("return_at")).toInstant();
                long daysSince = Duration.between(lastReturn, at).toDays();
                // 随机间隔 1~3 天再次出门
                int waitDays = 1 + Math.floorMod((latest.get("id") + ":gap").hashCode(), 3);
                if (daysSince >= waitDays) {
                    canDepart = true;
                }
            }
            if (canDepart) {
                String tripId = UUID.randomUUID().toString().replace("-", "");
                int hours = durationHoursForSteps(safeSteps);
                String quality = qualityForSteps(safeSteps);
                Instant returnAt = at.plus(hours, ChronoUnit.HOURS);
                db.update(
                    "INSERT INTO pet_travel_trip(id, user_id, pet_id, status, quality, departure_steps, duration_hours, departed_at, return_at, created_at, updated_at) " +
                    "VALUES(?, ?, ?, 'TRAVELING', ?, ?, ?, ?, ?, ?, ?)",
                    tripId, userId, targetPet, quality, safeSteps, hours,
                    Timestamp.from(at), Timestamp.from(returnAt), Timestamp.from(at), Timestamp.from(at)
                );
                latest = db.queryForMap("SELECT * FROM pet_travel_trip WHERE id = ?", tripId);
            }
        }

        Integer pendingCount = db.queryForObject(
            "SELECT COUNT(*) FROM user_souvenir WHERE user_id = ? AND pet_id = ? AND status = 'PENDING'",
            Integer.class, userId, targetPet
        );
        int pending = pendingCount == null ? 0 : pendingCount;
        int spentToday = stepsSpentToday(userId, today);
        int availableSteps = Math.max(0, safeSteps - spentToday);

        String homeState = "AT_HOME";
        if (latest != null && "TRAVELING".equals(latest.get("status"))) {
            homeState = "TRAVELING";
        } else if (pending > 0 || (latest != null && "GIFT_READY".equals(latest.get("status")))) {
            homeState = "GIFT_READY";
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("homeState", homeState);
        result.put("trip", tripToMap(latest));
        result.put("pendingGiftCount", pending);
        result.put("todayStepsSpent", spentToday);
        result.put("availableSteps", availableSteps);
        result.put("comfortableThreshold", COMFORTABLE_STEP_THRESHOLD);
        result.put("cannedCostSteps", CANNED_FOOD_COST_STEPS);
        result.put("businessDate", today);
        return result;
    }

    @Transactional
    public Map<String, Object> sendCannedFood(String auth, CannedFoodRequest body) {
        String userId = users.userId(auth);
        if (body == null || body.petId() == null || body.petId().isBlank()) {
            throw fail(HttpStatus.BAD_REQUEST, "INVALID_PET", "缺少小鸟标识");
        }
        String petId = body.petId().trim();
        int todaySteps = Math.max(0, body.todaySteps());
        var rows = db.queryForList(
            "SELECT * FROM pet_travel_trip WHERE user_id = ? AND pet_id = ? ORDER BY created_at DESC LIMIT 1 FOR UPDATE",
            userId, petId
        );
        if (rows.isEmpty()) {
            throw fail(HttpStatus.CONFLICT, "NO_ACTIVE_TRAVEL", "小鸟当前不在外出旅行中");
        }
        Map<String, Object> trip = rows.getFirst();
        Instant at = now();
        if (!"TRAVELING".equals(trip.get("status")) || !at.isBefore(((Timestamp) trip.get("return_at")).toInstant())) {
            throw fail(HttpStatus.CONFLICT, "NO_ACTIVE_TRAVEL", "本趟旅行已结束，未扣除步数");
        }
        String today = todayBeijing(at);
        String tripId = (String) trip.get("id");
        if (boolVal(trip.get("canned_sent"))) {
            throw fail(HttpStatus.CONFLICT, "CANNED_ALREADY_SENT", "本趟旅行已经寄过爱心罐头啦");
        }
        if (!boolVal(trip.get("help_triggered"))) {
            throw fail(HttpStatus.CONFLICT, "NO_HELP_REQUEST", "小鸟目前没有发起求助日记");
        }
        int spentToday = stepsSpentToday(userId, today);
        int available = todaySteps - spentToday;
        if (available < CANNED_FOOD_COST_STEPS) {
            throw fail(HttpStatus.BAD_REQUEST, "INSUFFICIENT_STEPS", "今日可用步数不足 3000 步");
        }

        String spendId = UUID.randomUUID().toString().replace("-", "");
        db.update(
            "INSERT INTO user_step_spend(id, user_id, business_date, steps_spent, trip_id, created_at) VALUES(?, ?, ?, ?, ?, ?)",
            spendId, userId, today, CANNED_FOOD_COST_STEPS, tripId, Timestamp.from(at)
        );
        db.update(
            "UPDATE pet_travel_trip SET quality = 'COMFORTABLE', canned_sent = TRUE, canned_steps_spent = ?, canned_sent_at = ?, updated_at = ? WHERE id = ?",
            CANNED_FOOD_COST_STEPS, Timestamp.from(at), Timestamp.from(at), tripId
        );

        Map<String, Object> status = travelStatus(auth, petId, todaySteps, false);
        status.put("thankYouMessage", "收到主人寄来的爱心罐头啦！吃得饱饱的，现在可以舒舒服服继续旅行，回家给你带好特产~");
        return status;
    }

    public Map<String, Object> listUserSouvenirs(String auth) {
        String userId = users.userId(auth);
        var rows = db.queryForList(
            "SELECT us.id, us.pet_id, us.trip_id, us.status, us.obtained_date, us.claimed_at, " +
            "s.id AS souvenir_id, s.code, s.name, s.tier, s.city_name, s.description, s.image_url " +
            "FROM user_souvenir us JOIN travel_souvenir s ON s.id = us.souvenir_id " +
            "WHERE us.user_id = ? ORDER BY us.created_at DESC",
            userId
        );
        List<Map<String, Object>> pending = new ArrayList<>();
        List<Map<String, Object>> claimed = new ArrayList<>();
        Map<String, Integer> claimedCountBySouvenir = new HashMap<>();
        Map<String, Integer> pendingCountBySouvenir = new HashMap<>();
        Map<String, String> latestDateBySouvenir = new HashMap<>();
        for (var r : rows) {
            String souvenirId = (String) r.get("souvenir_id");
            String obtainedDate = (String) r.get("obtained_date");
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.get("id"));
            item.put("petId", r.get("pet_id"));
            item.put("tripId", r.get("trip_id"));
            item.put("souvenirId", souvenirId);
            item.put("code", r.get("code"));
            item.put("name", r.get("name"));
            item.put("tier", r.get("tier"));
            item.put("cityName", r.get("city_name") == null ? "" : r.get("city_name"));
            item.put("description", r.get("description") == null ? "" : r.get("description"));
            item.put("imageUrl", r.get("image_url") == null ? "" : r.get("image_url"));
            item.put("obtainedDate", obtainedDate);
            Timestamp ca = (Timestamp) r.get("claimed_at");
            item.put("claimedAt", ca == null ? null : ca.toInstant().toString());
            if ("PENDING".equals(r.get("status"))) {
                pending.add(item);
                pendingCountBySouvenir.merge(souvenirId, 1, Integer::sum);
            } else {
                claimed.add(item);
                claimedCountBySouvenir.merge(souvenirId, 1, Integer::sum);
                latestDateBySouvenir.putIfAbsent(souvenirId, obtainedDate);
            }
        }

        // Full souvenir atlas: all enabled souvenirs, plus any disabled souvenir the user already owns.
        var catalogRows = db.queryForList(
            "SELECT id, code, name, tier, city_name, description, image_url, enabled, sort_order " +
            "FROM travel_souvenir ORDER BY sort_order ASC, created_at ASC"
        );
        List<Map<String, Object>> catalog = new ArrayList<>();
        int unlockedCount = 0;
        for (var c : catalogRows) {
            String sid = (String) c.get("id");
            int owned = claimedCountBySouvenir.getOrDefault(sid, 0);
            int pend = pendingCountBySouvenir.getOrDefault(sid, 0);
            boolean enabled = boolVal(c.get("enabled"));
            if (!enabled && owned == 0 && pend == 0) continue;
            boolean unlocked = owned > 0;
            if (unlocked) unlockedCount++;

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("souvenirId", sid);
            entry.put("code", c.get("code"));
            entry.put("name", c.get("name"));
            entry.put("tier", c.get("tier"));
            entry.put("cityName", c.get("city_name") == null ? "" : c.get("city_name"));
            entry.put("description", c.get("description") == null ? "" : c.get("description"));
            entry.put("imageUrl", c.get("image_url") == null ? "" : c.get("image_url"));
            entry.put("unlocked", unlocked);
            entry.put("ownedCount", owned);
            entry.put("pendingCount", pend);
            entry.put("latestObtainedDate", latestDateBySouvenir.getOrDefault(sid, ""));
            catalog.add(entry);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pending", pending);
        out.put("claimed", claimed);
        out.put("catalog", catalog);
        out.put("unlockedCount", unlockedCount);
        out.put("totalCount", catalog.size());
        return out;
    }

    @Transactional
    public Map<String, Object> claimSouvenir(String auth, String userSouvenirId) {
        String userId = users.userId(auth);
        Instant at = now();
        var rows = db.queryForList(
            "SELECT * FROM user_souvenir WHERE id = ? AND user_id = ?",
            userSouvenirId, userId
        );
        if (rows.isEmpty()) throw fail(HttpStatus.NOT_FOUND, "SOUVENIR_NOT_FOUND", "礼物记录不存在");
        Map<String, Object> row = rows.getFirst();
        if ("PENDING".equals(row.get("status"))) {
            db.update(
                "UPDATE user_souvenir SET status = 'CLAIMED', claimed_at = ? WHERE id = ?",
                Timestamp.from(at), userSouvenirId
            );
            String tripId = (String) row.get("trip_id");
            if (tripId != null && !tripId.isBlank()) {
                Integer remaining = db.queryForObject(
                    "SELECT COUNT(*) FROM user_souvenir WHERE trip_id = ? AND status = 'PENDING'",
                    Integer.class, tripId
                );
                if (remaining == null || remaining == 0) {
                    db.update(
                        "UPDATE pet_travel_trip SET status = 'COMPLETED', updated_at = ? WHERE id = ? AND status = 'GIFT_READY'",
                        Timestamp.from(at), tripId
                    );
                }
            }
        }
        return listUserSouvenirs(auth);
    }
}
