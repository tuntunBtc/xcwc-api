package com.yanji;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "app.analytics.admin-token=0123456789abcdef0123456789abcdef",
    "app.diary.delayed-reply-enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LaunchFeaturesTest {
    private static final String CHAR_ID = "8e70ab18e3505cf7b7f5eab41c17c8f8";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired RegistrationService users;
    @Autowired DiaryDelayedReplyService delayedReplies;

    private String previousRelease;
    private String fixtureRelease;

    @BeforeEach
    void seedPublishedCharacter() {
        previousRelease = db.queryForObject("SELECT published_id FROM content_workspace WHERE id=1", String.class);
        fixtureRelease = users.randomKey(16);
        String doc = """
            {"schemaVersion":1,"characters":[
              {"id":"%s","code":"GH","name":"桂花鸟","city":"杭州","adoptionEnabled":true}
            ],"appearances":[],"accessories":[],"pages":[],"products":[]}
            """.formatted(CHAR_ID);
        db.update("INSERT INTO content_release(id,workspace_version,payload,actor_id,created_at) VALUES(?,1,?,1,CURRENT_TIMESTAMP)",
            fixtureRelease, doc);
        db.update("UPDATE content_workspace SET published_id=? WHERE id=1", fixtureRelease);
    }

    @AfterEach
    void restorePublishedCharacter() {
        db.update("UPDATE content_workspace SET published_id=? WHERE id=1 AND published_id=?", previousRelease, fixtureRelease);
        db.update("DELETE FROM content_release WHERE id=?", fixtureRelease);
    }

    @Test
    void openCharacterAdoptionWorksAlongsideCodeAdoption() throws Exception {
        String userId = users.ensureWechatUser("wx_test_open", "openid_open_" + System.nanoTime());
        String token = users.issueSessionForUser(userId).token();

        var first = mvc.perform(post("/bird/v1/me/pets/adopt-character")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "requestId", "open_adopt_req_0001",
                    "characterId", CHAR_ID,
                    "nickname", "小桂花"
                ))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.outcome").value("SUCCEEDED"))
            .andExpect(jsonPath("$.openAdopt").value(true))
            .andExpect(jsonPath("$.pet.nickname").value("小桂花"))
            .andExpect(jsonPath("$.pet.characterId").value(CHAR_ID))
            .andReturn();
        String petId = json.readTree(first.getResponse().getContentAsString()).path("pet").path("petId").asText();

        // Second open-adopt of same character returns existing active open-adopted pet instead of duplicating.
        mvc.perform(post("/bird/v1/me/pets/adopt-character")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "requestId", "open_adopt_req_0002",
                    "characterId", CHAR_ID,
                    "nickname", "小桂花二号"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.created").value(false))
            .andExpect(jsonPath("$.pet.petId").value(petId));
    }

    @Test
    void publicRuntimeConfigAndFunnelEventsWork() throws Exception {
        mvc.perform(get("/bird/v1/config"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.shopEnabled").value(false))
            .andExpect(jsonPath("$.weidianAppId").value(""));

        String sid = "0123456789abcdef0123456789abcdef";
        mvc.perform(post("/bird/v1/analytics/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "event", "app_launch",
                    "source", "standee",
                    "sessionId", sid
                ))))
            .andExpect(status().isNoContent());

        mvc.perform(post("/bird/v1/analytics/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "event", "adopt_success",
                    "source", "box",
                    "sessionId", sid
                ))))
            .andExpect(status().isNoContent());

        mvc.perform(get("/admin/v1/bird/analytics/funnel")
                .header("Authorization", "Bearer 0123456789abcdef0123456789abcdef"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.byEvent[0].count").value(1))
            .andExpect(jsonPath("$.bySource.length()").value(2));
    }

    @Test
    void delayedDiaryReplySchedulesBetweenFiveAndThirtyMinutesAndDelivers() throws Exception {
        String userId = users.ensureWechatUser("wx_test_delayed", "openid_delayed_" + System.nanoTime());
        String token = users.issueSessionForUser(userId).token();
        LocalDate today = LocalDate.now(PetDiaryService.BUSINESS_ZONE);

        var res = mvc.perform(post("/bird/v1/me/character-diaries/" + CHAR_ID + "/" + today + "/entries")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                    "kind", "letter",
                    "requestId", "letter_req_" + System.nanoTime(),
                    "text", "今天去了西湖玩！"
                ))))
            .andExpect(status().isOk())
            .andReturn();

        var root = json.readTree(res.getResponse().getContentAsString());
        String letterId = root.path("letters").get(0).path("id").asText();
        assertThat(letterId).matches("[0-9a-f]{32}");
        assertThat(root.path("letters").get(0).path("reply").isNull()).isTrue();

        var row = db.queryForMap("SELECT due_at, created_at, delivered_at FROM character_diary_delayed_reply WHERE letter_id=?", letterId);
        Instant created = ((Timestamp) row.get("created_at")).toInstant();
        Instant due = ((Timestamp) row.get("due_at")).toInstant();
        long delaySec = java.time.Duration.between(created, due).getSeconds();
        assertThat(delaySec).isBetween(300L, 1800L);
        assertThat(row.get("delivered_at")).isNull();

        mvc.perform(post("/bird/v1/me/character-diaries/" + CHAR_ID + "/" + today + "/letters/" + letterId + "/draft-reply")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("text", "西湖风很舒服吧！下次带我一起去～"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.saved").value(true));

        db.update("UPDATE character_diary_delayed_reply SET due_at=? WHERE letter_id=?", Timestamp.from(Instant.now().minusSeconds(5)), letterId);
        var dueList = delayedReplies.due();
        assertThat(dueList).anyMatch(p -> p.letterId().equals(letterId));
        for (var item : dueList) delayedReplies.deliver(item);

        mvc.perform(get("/bird/v1/me/character-diaries/" + CHAR_ID + "/" + today)
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.letters[0].reply").value("西湖风很舒服吧！下次带我一起去～"))
            .andExpect(jsonPath("$.unreadCount").value(1));
    }
}
