package com.yanji;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SingleOwnerAndAdminAdoptionTest {
    @Autowired RegistrationService registration;
    @Autowired CloudPetService cloudPets;
    @Autowired PointsService points;
    @Autowired AdminIdentityService adminIdentity;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    String userA, userB, userAId, userBId, birdId, birdCode;
    String adminToken, readerToken;

    String key() { return UUID.randomUUID().toString(); }

    @BeforeEach
    void setup() {
        for (String table : List.of(
                "pet_operation", "pet_inventory_ledger", "pet_state",
                "checkin_work", "checkin_reward_source", "checkin_reward_day",
                "bird_binding", "points_ledger", "user_skin", "bird", "auth_session", "app_user",
                "admin_session", "admin_login_attempt")) {
            jdbc.update("DELETE FROM " + table);
        }
        var sa = registration.register("owner_a", "password-12345");
        var sb = registration.register("owner_b", "password-12345");
        userA = "Bearer " + sa.token();
        userB = "Bearer " + sb.token();
        userAId = registration.userId(userA);
        userBId = registration.userId(userB);

        var provisioned = registration.provision();
        birdId = provisioned.id();
        birdCode = "HZ-HY-998877665544";
        jdbc.update("UPDATE bird SET bird_code=?, ip_code='HY', code_city='HZ', active=TRUE WHERE id=?", birdCode, birdId);

        // Prepare admin (role 1 with adoption:read) and content-only reader (role 4 without adoption:read).
        jdbc.update("DELETE FROM sys_user_role WHERE user_id IN (901, 902)");
        jdbc.update("DELETE FROM sys_user WHERE user_id IN (901, 902)");
        var enc = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4);
        jdbc.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag,create_time) VALUES(901,'ops_admin','管理员',?,'0','0',CURRENT_TIMESTAMP)", enc.encode("AdminPass123456"));
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(901,1)");
        jdbc.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag,create_time) VALUES(902,'content_reader','只读内容',?,'0','0',CURRENT_TIMESTAMP)", enc.encode("ReaderPass123456"));
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(902,4)");

        adminToken = "Bearer " + adminIdentity.login("ops_admin", "AdminPass123456").get("token");
        readerToken = "Bearer " + adminIdentity.login("content_reader", "ReaderPass123456").get("token");
    }

    @Test
    void fullLifecycleHistoryAndStaleReleaseProtectionAndAdminViews() throws Exception {
        // 1. A adopts -> A releases -> A re-adopts -> stale release replay does not break 2nd adoption -> A releases -> B adopts
        var first = registration.adopt(userA, birdId, key(), "一宝");
        assertThat(points.wallet(userA).balance()).isEqualTo(5);

        String releaseReq1 = key();
        var rel1 = registration.release(userA, first.bindingId(), releaseReq1, first.ownershipId());
        assertThat(rel1.released()).isTrue();
        assertThat(rel1.replayed()).isFalse();
        assertThat(registration.mine(userA)).isEmpty();

        var second = registration.adopt(userA, birdId, key(), "二宝");
        assertThat(second.bindingId()).isEqualTo(first.bindingId()); // Original owner restores previous binding & records
        assertThat(points.wallet(userA).balance()).isEqualTo(5); // Welcome reward only once per account

        // Delayed replay of first release request returns original receipt and must NOT release second binding
        var replayRel1 = registration.release(userA, first.bindingId(), releaseReq1, first.ownershipId());
        assertThat(replayRel1.replayed()).isTrue();
        assertThat(registration.mine(userA)).singleElement().extracting("name").isEqualTo("二宝");

        assertThat(second.ownershipId()).isNotEqualTo(first.ownershipId());
        cloudPets.initializeAccount(userA);
        mvc.perform(get("/bird/v1/me/pets").header("Authorization", userA))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].ownershipId").value(second.ownershipId()));
        mvc.perform(post("/bird/v1/me/pets/" + second.bindingId() + "/release")
                .header("Authorization", userA).contentType("application/json")
                .content(json.writeValueAsString(java.util.Map.of("requestId", key()))))
            .andExpect(status().isBadRequest());
        for (String path : List.of("/bird/v1/me/pets/", "/bird/v1/me/bindings/")) {
            mvc.perform(post(path + second.bindingId() + "/release")
                    .header("Authorization", userA).contentType("application/json")
                    .content("{\"requestId\":\"" + key() + "\",\"ownershipId\":\"" + first.ownershipId() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OWNERSHIP_CHANGED"));
        }
        assertThat(registration.binding(userA, birdId).ownershipId()).isEqualTo(second.ownershipId());
        jdbc.update("UPDATE bird_binding SET nickname='新名字',created_at='2020-01-01 00:00:00' WHERE id=?", second.bindingId());
        mvc.perform(get("/admin/v1/adoptions/users/" + userAId).header("Authorization", adminToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.currentBirds[0].nickname").value("新名字"));
        String adopted = jdbc.queryForObject("SELECT adopted_at FROM bird_binding_history WHERE id=?",
            java.sql.Timestamp.class, second.ownershipId()).toInstant().toString();
        mvc.perform(get("/admin/v1/adoptions/birds/" + birdCode).header("Authorization", adminToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.ownership.currentOwner.adoptedAt").value(adopted));
        // Release second binding via CloudPetController endpoint
        mvc.perform(post("/bird/v1/me/pets/" + second.bindingId() + "/release")
                        .header("Authorization", userA)
                        .contentType("application/json")
                        .content("{\"requestId\":\"" + key() + "\",\"ownershipId\":\"" + second.ownershipId() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.released").value(true))
                .andExpect(jsonPath("$.ownershipId").value(second.ownershipId()));

        // B adopts now (new owner gets a brand-new binding, isolated from A's history/diary)
        var bBinding = registration.adopt(userB, birdId, key(), "乙小鸟");
        assertThat(bBinding.bound()).isTrue();
        assertThat(bBinding.bindingId()).isNotEqualTo(first.bindingId());

        // Admin user A detail: 0 current, 2 released history rows
        mvc.perform(get("/admin/v1/adoptions/users/" + userAId).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.activeBirdCount").value(0))
                .andExpect(jsonPath("$.user.historyCount").value(2))
                .andExpect(jsonPath("$.currentBirds.length()").value(0))
                .andExpect(jsonPath("$.history.length()").value(2));

        // Admin user B detail: 1 current, 1 history
        mvc.perform(get("/admin/v1/adoptions/users/" + userBId).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.activeBirdCount").value(1))
                .andExpect(jsonPath("$.currentBirds[0].birdCode").value(birdCode));

        // Admin birdCode detail: current owner is B, 3 history segments; also test pasting full NFC link
        String fullLink = "https://xcwh.example.com/register.html?birdCode=" + birdCode;
        mvc.perform(get("/admin/v1/adoptions/birds").param("query", fullLink).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extractedCode").value(birdCode))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].ownership.currentOwner.userId").value(userBId))
                .andExpect(jsonPath("$.items[0].ownership.historyCount").value(3));

        // Admin bird filter by userId (matches both historical and current owners)
        mvc.perform(get("/admin/v1/adoptions/birds").param("userId", userAId).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].entity.birdCode").value(birdCode));

        mvc.perform(get("/admin/v1/adoptions/birds/" + birdCode).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownership.status").value("ADOPTED"))
                .andExpect(jsonPath("$.ownership.currentOwner.userId").value(userBId))
                .andExpect(jsonPath("$.history.length()").value(3));
    }

    @Test
    void concurrentTwoUsersOnlyOneWins() throws Exception {
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<String> taskA = () -> {
                start.await();
                try {
                    registration.adopt(userA, birdId, key(), "甲鸟");
                    return "WIN_A";
                } catch (RegistrationService.Failure f) {
                    return f.code;
                }
            };
            Callable<String> taskB = () -> {
                start.await();
                try {
                    registration.adopt(userB, birdId, key(), "乙鸟");
                    return "WIN_B";
                } catch (RegistrationService.Failure f) {
                    return f.code;
                }
            };
            var fa = pool.submit(taskA);
            var fb = pool.submit(taskB);
            start.countDown();
            var outcomes = List.of(fa.get(15, TimeUnit.SECONDS), fb.get(15, TimeUnit.SECONDS));
            assertThat(outcomes).contains("BIRD_ALREADY_ADOPTED");
            assertThat(outcomes.stream().filter(s -> s.startsWith("WIN_")).count()).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bird_binding WHERE active_bird_id=?", Integer.class, birdId)).isEqualTo(1);
    }

    @Test
    void inactiveBirdStillQueryableInAdminAndPermissionIsolated() throws Exception {
        registration.adopt(userA, birdId, key(), "停用鸟");
        jdbc.update("UPDATE bird SET active=FALSE WHERE id=?", birdId);

        // Inactive bird still queryable by birdCode with owner + history + unavailable flag
        // Admin bird filter by userId (matches both historical and current owners)
        mvc.perform(get("/admin/v1/adoptions/birds").param("userId", userAId).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].entity.birdCode").value(birdCode));

        mvc.perform(get("/admin/v1/adoptions/birds/" + birdCode).header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entity.active").value(false))
                .andExpect(jsonPath("$.ownership.canAdopt").value(false))
                .andExpect(jsonPath("$.ownership.currentOwner.userId").value(userAId))
                .andExpect(jsonPath("$.history.length()").value(1));

        // Content-only reader (role 4) is forbidden from both adoption admin endpoints
        mvc.perform(get("/admin/v1/adoptions/users").header("Authorization", readerToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/v1/adoptions/birds/" + birdCode).header("Authorization", readerToken))
                .andExpect(status().isForbidden());
    }
}
