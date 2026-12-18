package com.yanji;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdoptionCodeTaskTest {
    private static final String GUIHUA_CHAR_ID = "11112222333344445555666677778888";

    @Autowired RegistrationService registration;
    @Autowired AdminIdentityService adminIdentity;
    @Autowired BirdSnowflake snowflake;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    String userA;
    String adminToken, readerToken;

    @BeforeEach
    void setup() {
        for (String table : List.of(
                "pet_operation", "pet_inventory_ledger", "pet_state",
                "checkin_work", "checkin_reward_source", "checkin_reward_day",
                "bird_binding_history", "bird_binding", "points_ledger", "user_skin",
                "content_entity", "bird", "adoption_code_task", "auth_session", "app_user",
                "admin_session", "admin_login_attempt")) {
            jdbc.update("DELETE FROM " + table);
        }

        // Seed published release containing 桂花鸟 IP.
        String payload = """
            {
              "characters": [
                {
                  "id": "%s",
                  "code": "ZJ-HZ-GUIHUA",
                  "name": "桂花鸟",
                  "adoptionEnabled": true,
                  "brand": {
                    "cityName": "杭州",
                    "cityCode": "ZJ-HZ"
                  }
                }
              ]
            }
            """.formatted(GUIHUA_CHAR_ID);
        jdbc.update("UPDATE content_workspace SET published_id = NULL WHERE id = 1");
        jdbc.update("DELETE FROM content_release WHERE id = 'rel_guihua_test'");
        jdbc.update("INSERT INTO content_release(id, workspace_version, payload, actor_id, created_at) VALUES('rel_guihua_test', 1, ?, 1, CURRENT_TIMESTAMP)", payload);
        jdbc.update("UPDATE content_workspace SET published_id = 'rel_guihua_test' WHERE id = 1");

        // Ensure GH starts disabled in bird_ip_code to verify auto-enable on task creation.
        jdbc.update("UPDATE bird_ip_code SET enabled = FALSE WHERE code = 'GH'");

        var sa = registration.register("gh_user_a", "password-12345");
        userA = "Bearer " + sa.token();

        jdbc.update("DELETE FROM sys_user_role WHERE user_id IN (911, 912)");
        jdbc.update("DELETE FROM sys_user WHERE user_id IN (911, 912)");
        var enc = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4);
        jdbc.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag,create_time) VALUES(911,'task_admin','管理员',?,'0','0',CURRENT_TIMESTAMP)", enc.encode("AdminPass123456"));
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(911,1)");
        jdbc.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag,create_time) VALUES(912,'task_reader','只读内容',?,'0','0',CURRENT_TIMESTAMP)", enc.encode("ReaderPass123456"));
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(912,4)");

        adminToken = "Bearer " + adminIdentity.login("task_admin", "AdminPass123456").get("token");
        readerToken = "Bearer " + adminIdentity.login("task_reader", "ReaderPass123456").get("token");
    }

    @AfterEach
    void cleanup() {
        for (String table : List.of(
                "pet_operation", "pet_inventory_ledger", "pet_state",
                "checkin_work", "checkin_reward_source", "checkin_reward_day",
                "bird_binding_history", "bird_binding", "points_ledger", "user_skin",
                "content_entity", "bird", "adoption_code_task", "auth_session", "app_user",
                "admin_session", "admin_login_attempt")) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("UPDATE content_workspace SET published_id = NULL WHERE id = 1");
        jdbc.update("DELETE FROM content_release WHERE id = 'rel_guihua_test'");
        jdbc.update("UPDATE bird_ip_code SET enabled = FALSE WHERE code = 'GH'");
    }

    @Test
    void fullTaskLifecycleExportToggleAndSingleBirdControl() throws Exception {
        // 1. Brand options suggest GH for 桂花鸟 and return NFC base URL.
        String optsRes = mvc.perform(get("/admin/v1/adoptions/brand-options")
                .header("Authorization", adminToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode optsJson = json.readTree(optsRes);
        assertThat(optsJson.path("nfcPublicBaseUrl").asText()).isEqualTo("https://bird.xinchengip.com");
        assertThat(optsJson.path("items").get(0).path("characterId").asText()).isEqualTo(GUIHUA_CHAR_ID);
        assertThat(optsJson.path("items").get(0).path("suggestedIpCode").asText()).isEqualTo("GH");

        // 2. Create task for 10 桂花鸟 with initialActive=false (factory safety switch).
        String createBody = json.writeValueAsString(Map.of(
            "taskName", "桂花鸟-杭州A工厂首批测试",
            "characterId", GUIHUA_CHAR_ID,
            "count", 10,
            "batchNo", "GH-FACTA-01",
            "initialActive", false,
            "remark", "出货前先停用"
        ));
        String createRes = mvc.perform(post("/admin/v1/adoptions/tasks")
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode created = json.readTree(createRes);
        String taskId = created.path("taskId").asText();
        assertThat(created.path("totalCount").asInt()).isEqualTo(10);
        assertThat(created.path("activeCount").asInt()).isEqualTo(0);
        assertThat(created.path("inactiveCount").asInt()).isEqualTo(10);
        assertThat(created.path("status").asText()).isEqualTo("INACTIVE");
        assertThat(created.path("ipCode").asText()).isEqualTo("GH");
        assertThat(created.path("codeCity").asText()).isEqualTo("ZJ-HZ");

        // All 10 birds mapped to 桂花鸟 in content_entity.
        int mapped = jdbc.queryForObject(
            "SELECT COUNT(*) FROM bird b JOIN content_entity ce ON ce.bird_id = b.id WHERE b.task_id = ? AND ce.character_id = ?",
            Integer.class, taskId, GUIHUA_CHAR_ID);
        assertThat(mapped).isEqualTo(10);

        // Fetch birds in this task.
        String listBirdsRes = mvc.perform(get("/admin/v1/adoptions/birds")
                .param("taskId", taskId)
                .header("Authorization", adminToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode birdsJson = json.readTree(listBirdsRes);
        assertThat(birdsJson.path("total").asInt()).isEqualTo(10);
        String firstBirdId = birdsJson.path("items").get(0).path("entity").path("birdId").asText();
        String firstBirdCode = birdsJson.path("items").get(0).path("entity").path("birdCode").asText();
        String secondBirdCode = birdsJson.path("items").get(1).path("entity").path("birdCode").asText();
        assertThat(firstBirdCode).startsWith("ZJ-HZ-GH-");
        assertThat(birdsJson.path("items").get(0).path("entity").path("nfcUrl").asText())
            .isEqualTo("https://bird.xinchengip.com/register.html?birdCode=" + firstBirdCode);

        // Adoption fails while task is inactive.
        assertThatThrownBy(() -> registration.adopt(userA, firstBirdId, UUID.randomUUID().toString(), "小桂"))
            .isInstanceOf(RegistrationService.Failure.class)
            .hasMessageContaining("已停用");

        // 3. One-click enable task (factory shipped).
        String enableRes = mvc.perform(post("/admin/v1/adoptions/tasks/{taskId}/status", taskId)
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":true}"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode enableJson = json.readTree(enableRes);
        assertThat(enableJson.path("affectedCount").asInt()).isEqualTo(10);
        assertThat(enableJson.path("task").path("status").asText()).isEqualTo("ACTIVE");

        // Now user A adopts the first bird.
        var adopted = registration.adopt(userA, firstBirdId, UUID.randomUUID().toString(), "小桂");
        assertThat(adopted.bindingId()).isNotBlank();

        // 4. Safe disable task (includeAdopted=false): disables 9 unadopted, protects 1 adopted.
        String disableSafeRes = mvc.perform(post("/admin/v1/adoptions/tasks/{taskId}/status", taskId)
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false,\"includeAdopted\":false}"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode disableSafeJson = json.readTree(disableSafeRes);
        assertThat(disableSafeJson.path("affectedCount").asInt()).isEqualTo(9);
        assertThat(disableSafeJson.path("skippedAdoptedCount").asInt()).isEqualTo(1);
        assertThat(disableSafeJson.path("task").path("status").asText()).isEqualTo("PARTIAL");
        assertThat(disableSafeJson.path("task").path("activeCount").asInt()).isEqualTo(1);
        assertThat(disableSafeJson.path("task").path("adoptedCount").asInt()).isEqualTo(1);

        // Force disable task (includeAdopted=true): disables the remaining adopted bird too.
        String disableForceRes = mvc.perform(post("/admin/v1/adoptions/tasks/{taskId}/status", taskId)
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false,\"includeAdopted\":true}"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(disableForceRes).path("affectedCount").asInt()).isEqualTo(1);
        assertThat(json.readTree(disableForceRes).path("task").path("status").asText()).isEqualTo("INACTIVE");

        // Re-enable task restores all 10 birds.
        mvc.perform(post("/admin/v1/adoptions/tasks/{taskId}/status", taskId)
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.affectedCount").value(10))
            .andExpect(jsonPath("$.task.status").value("ACTIVE"));

        // 5. Single bird disable & re-enable.
        mvc.perform(post("/admin/v1/adoptions/birds/{code}/status", secondBirdCode)
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.entity.active").value(false));

        mvc.perform(post("/admin/v1/adoptions/birds/{code}/status", secondBirdCode)
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.entity.active").value(true));

        // 6. Export task as native .xlsx and verify sheet XML content.
        byte[] xlsxBytes = mvc.perform(get("/admin/v1/adoptions/tasks/{taskId}/export", taskId)
                .param("scope", "ALL")
                .header("Authorization", adminToken))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("spreadsheetml.sheet")))
            .andReturn().getResponse().getContentAsByteArray();

        String sheetXml = extractZipEntry(xlsxBytes, "xl/worksheets/sheet1.xml");
        assertThat(sheetXml).contains("领养码");
        assertThat(sheetXml).contains("NFC领取链接");
        assertThat(sheetXml).contains(firstBirdCode);
        assertThat(sheetXml).contains("https://bird.xinchengip.com/register.html?birdCode=" + firstBirdCode);
        assertThat(sheetXml).contains("GH-FACTA-01");

        // Verify exportCount incremented.
        mvc.perform(get("/admin/v1/adoptions/tasks/{taskId}", taskId)
                .header("Authorization", adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.exportCount").value(1))
            .andExpect(jsonPath("$.lastExportedAt").isNotEmpty());

        // 7. Permission isolation: reader without adoption:manage gets 403.
        mvc.perform(post("/admin/v1/adoptions/tasks")
                .header("Authorization", readerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
            .andExpect(status().isForbidden());
        mvc.perform(get("/admin/v1/adoptions/tasks/{taskId}/export", taskId)
                .header("Authorization", readerToken))
            .andExpect(status().isForbidden());
    }

    @Test
    void batchCreate3000BirdsAndExportXlsx() throws Exception {
        String createBody = json.writeValueAsString(Map.of(
            "taskName", "桂花鸟-工厂3000只大货",
            "characterId", GUIHUA_CHAR_ID,
            "count", 3000,
            "batchNo", "GH-FACTORY-3000",
            "initialActive", false,
            "remark", "3000只批量压测"
        ));
        String res = mvc.perform(post("/admin/v1/adoptions/tasks")
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode created = json.readTree(res);
        String taskId = created.path("taskId").asText();
        assertThat(created.path("totalCount").asInt()).isEqualTo(3000);

        int distinctCodes = jdbc.queryForObject(
            "SELECT COUNT(DISTINCT bird_code) FROM bird WHERE task_id = ?", Integer.class, taskId);
        assertThat(distinctCodes).isEqualTo(3000);

        byte[] xlsxBytes = mvc.perform(get("/admin/v1/adoptions/tasks/{taskId}/export", taskId)
                .header("Authorization", adminToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();
        String sheetXml = extractZipEntry(xlsxBytes, "xl/worksheets/sheet1.xml");
        assertThat(sheetXml).contains("r=\"3001\"");
    }

    private static String extractZipEntry(byte[] zipBytes, String entryName) throws Exception {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entryName.equals(entry.getName())) {
                    return new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new AssertionError("Missing zip entry: " + entryName);
    }
}
