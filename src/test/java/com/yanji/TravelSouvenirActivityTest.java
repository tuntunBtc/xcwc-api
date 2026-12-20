package com.yanji;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:travelsouvenir;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.flyway.locations=classpath:db/migration"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class TravelSouvenirActivityTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;

    private static String sha256(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String seedAdminToken() {
        long actor = 963288L;
        db.update(
            "MERGE INTO sys_user(user_id, user_name, nick_name, password, status, del_flag, create_time) KEY(user_id) " +
            "VALUES(?, 'travel_ops', 'ops', 'unused', '0', '0', CURRENT_TIMESTAMP)",
            actor
        );
        db.update("MERGE INTO sys_user_role(user_id, role_id) KEY(user_id, role_id) VALUES(?, 1)", actor);
        String raw = "adm_" + "2".repeat(64);
        String hash = RegistrationService.digest(raw);
        db.update(
            "MERGE INTO admin_session(token_hash, user_id, expires_at) KEY(token_hash) VALUES(?, ?, ?)",
            hash, actor, Timestamp.from(Instant.now().plus(1, ChronoUnit.DAYS))
        );
        return "Bearer " + raw;
    }

    private String seedUserToken(String userId) {
        db.update(
            "MERGE INTO app_user(id, username, password_hash, created_at, points_balance, state_version, cloud_pet_enabled) KEY(id) " +
            "VALUES(?, ?, 'unused', CURRENT_TIMESTAMP, 0, 1, TRUE)",
            userId, "travel_user_01"
        );
        String raw = "3".repeat(64);
        String hash = RegistrationService.digest(raw);
        db.update(
            "MERGE INTO auth_session(token_hash, user_id, expires_at) KEY(token_hash) VALUES(?, ?, ?)",
            hash, userId, Timestamp.from(Instant.now().plus(1, ChronoUnit.DAYS))
        );
        return "Bearer " + raw;
    }

    @Test
    void durationAndQualityThresholdsMatchSpec() {
        assertEquals(36, TravelSouvenirService.durationHoursForSteps(3000));
        assertEquals(48, TravelSouvenirService.durationHoursForSteps(4000));
        assertEquals(48, TravelSouvenirService.durationHoursForSteps(9999));
        assertEquals(120, TravelSouvenirService.durationHoursForSteps(10000));
        assertEquals("POOR", TravelSouvenirService.qualityForSteps(6999));
        assertEquals("COMFORTABLE", TravelSouvenirService.qualityForSteps(7000));
    }

    @Test
    void adminActivitiesAndSouvenirsCrudAndPublicReadWork() throws Exception {
        String admin = seedAdminToken();
        // Pre-seeded 10 souvenirs
        mvc.perform(get("/admin/v1/bird/souvenirs").header("Authorization", admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(10));

        // Create & publish activity
        var created = mvc.perform(post("/admin/v1/bird/activities")
                .header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"寻羽记测试活动\",\"summary\":\"限时折扣\",\"contentHtml\":\"<p>欢迎参加</p>\",\"published\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("寻羽记测试活动"))
            .andReturn().getResponse().getContentAsString();
        String actId = json.readTree(created).get("id").asText();

        mvc.perform(get("/bird/v1/activities"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].id").value(actId));
        mvc.perform(get("/bird/v1/activities/" + actId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.contentHtml").value("<p>欢迎参加</p>"));

        // Unpublish hides from public
        mvc.perform(post("/admin/v1/bird/activities/" + actId + "/toggle")
                .header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"published\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.published").value(false));
        mvc.perform(get("/bird/v1/activities/" + actId))
            .andExpect(status().isNotFound());
    }

    @Test
    void poorTripTriggersHelpCannedFoodUpgradesToSpecialtyAndClaims() throws Exception {
        String userId = "u_travel_00000000000000000000001";
        String userAuth = seedUserToken(userId);
        String petId = "pet_travel_01";
        String tripId = "trip0000000000000000000000000001";
        Instant now = Instant.now();

        // Seed an in-progress POOR trip departed 2 hours ago (so help diary will trigger)
        db.update(
            "INSERT INTO pet_travel_trip(id, user_id, pet_id, status, quality, departure_steps, duration_hours, departed_at, return_at, created_at, updated_at) " +
            "VALUES(?, ?, ?, 'TRAVELING', 'POOR', 3000, 36, ?, ?, ?, ?)",
            tripId, userId, petId,
            Timestamp.from(now.minus(2, ChronoUnit.HOURS)),
            Timestamp.from(now.plus(34, ChronoUnit.HOURS)),
            Timestamp.from(now.minus(2, ChronoUnit.HOURS)),
            Timestamp.from(now.minus(2, ChronoUnit.HOURS))
        );

        // Status triggers 1x help diary
        mvc.perform(get("/bird/v1/me/travel/status?petId=" + petId + "&todaySteps=2000").header("Authorization", userAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.homeState").value("TRAVELING"))
            .andExpect(jsonPath("$.trip.helpTriggered").value(true))
            .andExpect(jsonPath("$.availableSteps").value(2000));

        // Sending canned food with only 2000 steps fails with INSUFFICIENT_STEPS
        mvc.perform(post("/bird/v1/me/travel/canned-food")
                .header("Authorization", userAuth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("petId", petId, "todaySteps", 2000))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INSUFFICIENT_STEPS"));

        // Sending canned food with 3500 steps succeeds, upgrades quality to COMFORTABLE, leaves 500 available steps
        mvc.perform(post("/bird/v1/me/travel/canned-food")
                .header("Authorization", userAuth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("petId", petId, "todaySteps", 3500))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.trip.quality").value("COMFORTABLE"))
            .andExpect(jsonPath("$.trip.cannedSent").value(true))
            .andExpect(jsonPath("$.todayStepsSpent").value(3000))
            .andExpect(jsonPath("$.availableSteps").value(500));

        // Fast-forward return_at to past -> returns GIFT_READY with a specialty souvenir
        db.update("UPDATE pet_travel_trip SET return_at = ? WHERE id = ?", Timestamp.from(now.minus(1, ChronoUnit.MINUTES)), tripId);
        mvc.perform(get("/bird/v1/me/travel/status?petId=" + petId + "&todaySteps=3500").header("Authorization", userAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.homeState").value("GIFT_READY"))
            .andExpect(jsonPath("$.pendingGiftCount").value(1));

        // A second pet stays home while the account still has the first pet's pending gift.
        mvc.perform(get("/bird/v1/me/travel/status?petId=other-pet&allowAutoDepart=false").header("Authorization", userAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.homeState").value("AT_HOME"))
            .andExpect(jsonPath("$.pendingGiftCount").value(0));

        // Claim the pending souvenir -> moves to claimed and completes trip
        String listBody = mvc.perform(get("/bird/v1/me/souvenirs").header("Authorization", userAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pending.length()").value(1))
            .andExpect(jsonPath("$.pending[0].tier").value("specialty"))
            .andReturn().getResponse().getContentAsString();
        String usId = json.readTree(listBody).get("pending").get(0).get("id").asText();

        mvc.perform(post("/bird/v1/me/souvenirs/" + usId + "/claim").header("Authorization", userAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pending.length()").value(0))
            .andExpect(jsonPath("$.claimed.length()").value(1));
        mvc.perform(get("/bird/v1/me/travel/status?petId=" + petId + "&allowAutoDepart=false").header("Authorization", userAuth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.homeState").value("AT_HOME"))
            .andExpect(jsonPath("$.pendingGiftCount").value(0));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void expiredTripRejectsFoodAndCanDepartAgainWithoutSouvenirs() throws Exception {
        String user = "u_travel_00000000000000000000001";
        String auth = seedUserToken(user);
        Timestamp start = Timestamp.from(Instant.now().minus(2, ChronoUnit.DAYS));
        db.update("""
            INSERT INTO pet_travel_trip(id,user_id,pet_id,status,quality,departure_steps,duration_hours,
                departed_at,return_at,help_triggered,created_at,updated_at)
            VALUES('expired',?,'pet-expired','TRAVELING','POOR',3000,36,?,?,TRUE,?,?)
            """, user, start, Timestamp.from(Instant.now().minusSeconds(1)), start, start);
        mvc.perform(post("/bird/v1/me/travel/canned-food").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("petId", "pet-expired", "todaySteps", 9000))))
            .andExpect(status().isConflict());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM user_step_spend WHERE trip_id='expired'", Integer.class));
        db.update("UPDATE travel_souvenir SET enabled=FALSE");
        String path = "/bird/v1/me/travel/status?petId=pet-expired&todaySteps=9000";
        mvc.perform(get(path).header("Authorization", auth))
            .andExpect(jsonPath("$.trip.status").value("COMPLETED"))
            .andExpect(jsonPath("$.trip.quality").value("POOR"))
            .andExpect(jsonPath("$.trip.cannedSent").value(false));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM user_souvenir WHERE trip_id='expired'", Integer.class));
        db.update("UPDATE pet_travel_trip SET status='GIFT_READY', return_at=? WHERE id='expired'",
            Timestamp.from(Instant.now().minus(4, ChronoUnit.DAYS)));
        mvc.perform(get(path).header("Authorization", auth))
            .andExpect(jsonPath("$.trip.status").value("TRAVELING"));
        assertEquals("COMPLETED", db.queryForObject("SELECT status FROM pet_travel_trip WHERE id='expired'", String.class));
    }
}
