package com.yanji;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "app.diary.companion-enabled=true",
    "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:diary_companion;MODE=MySQL;DB_CLOSE_DELAY=-1}"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class DiaryCompanionTest {
    // 08:00 in Shanghai: the first 12-hour cycle coincides with an evening reminder.
    private static final Instant START = Instant.parse("2026-12-03T00:00:00Z");
    private static final String ROLE = "8e70ab18e3505cf7b7f5eab41c17c8f8";
    private static final String OTHER = "7593cb6486314e6baa8186fc430f3ca1";
    private static final Duration CYCLE = Duration.ofHours(12);
    @Autowired RegistrationService users;
    @Autowired DiaryCompanionSchedule schedule;
    @Autowired DiaryCompanionService companions;
    @Autowired CharacterDiaryService diaries;
    @Autowired DiaryPlanService plans;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @MockitoBean Clock clock;
    // Each run explicitly invokes the normal scheduled entry point against a controlled clock.
    @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS) TaskScheduler scheduler;
    private Instant now;
    private String auth, user, previousRelease, fixtureRelease;

    @BeforeEach void createNotebookOwner() {
        now = START;
        when(clock.instant()).thenAnswer(i -> now);
        db.update("DELETE FROM character_diary_companion");
        db.update("UPDATE character_diary_companion_state SET enabled_at=NULL,binding_cursor='',entry_cursor=0 WHERE id=1");
        previousRelease = db.queryForObject("SELECT published_id FROM content_workspace WHERE id=1", String.class);
        fixtureRelease = users.randomKey(16);
        String document = """
            {"schemaVersion":1,"characters":[
              {"id":"%s","name":"桂花鸟","adoptionEnabled":true},
              {"id":"%s","name":"西湖小黄莺","adoptionEnabled":true}
            ],"appearances":[],"accessories":[],"pages":[],"products":[]}
            """.formatted(ROLE, OTHER);
        db.update("INSERT INTO content_release(id,workspace_version,payload,actor_id,created_at) VALUES(?,1,?,1,CURRENT_TIMESTAMP)",
                fixtureRelease, document);
        db.update("UPDATE content_workspace SET published_id=? WHERE id=1", fixtureRelease);
        auth = newAccount();
        user = users.userId(auth);
    }

    @AfterEach void restorePublishedContent() {
        db.update("UPDATE content_workspace SET published_id=? WHERE id=1 AND published_id=?", previousRelease, fixtureRelease);
        db.update("DELETE FROM content_release WHERE id=?", fixtureRelease);
    }

    private String newAccount() {
        return "Bearer " + users.register("diary_" + users.randomKey(6), "isolated-test-password").token();
    }

    private String bird() {
        String bird = users.provision().id();
        db.update("INSERT INTO content_entity(bird_id,character_id) VALUES(?,?)", bird, ROLE);
        return bird;
    }

    private String adopt(String account, String bird, Instant hatched) {
        var binding = users.adopt(account, bird, users.randomKey(16), "小桂");
        db.update("UPDATE bird_binding SET hatched_at=?,created_at=? WHERE id=?",
                Timestamp.from(hatched), Timestamp.from(hatched), binding.bindingId());
        return binding.bindingId();
    }

    private LocalDate date() { return now.atZone(PetDiaryService.BUSINESS_ZONE).toLocalDate(); }
    private int messageCount(String owner, String role, String pet) {
        return db.queryForObject("""
            SELECT COUNT(*) FROM character_diary_entry
            WHERE user_id=? AND character_id=? AND pet_id=? AND kind='owner_message'
            """, Integer.class, owner, role, pet);
    }

    @Test void unopenedAdoptedBookWaitsTwelveHoursAndSendsAgainAfterAnotherCycle() throws Exception {
        String pet = adopt(auth, bird(), START.minus(Duration.ofDays(45)));
        String path = "/bird/v1/me/character-diaries/" + ROLE;
        var book = new DiaryBook(user, ROLE, pet);
        schedule.tick();
        now = START.plus(CYCLE).minusSeconds(1);
        schedule.tick();
        assertThat(companions.deliver(book)).isFalse();
        assertThat(messageCount(user, ROLE, pet)).isZero();

        now = START.plus(CYCLE);
        companions.discover();
        assertThat(companions.due()).contains(book);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var write = (java.util.concurrent.Callable<Boolean>) () -> { start.await(); return companions.deliver(book); };
            var one = pool.submit(write);
            var two = pool.submit(write);
            start.countDown();
            assertThat(List.of(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        schedule.tick();
        var day = diaries.day(auth, ROLE, pet, date());
        assertThat(day.ownerMessages()).singleElement().satisfies(m -> {
            assertThat(m.text()).isNotBlank();
            assertThat(m.createdAt()).isEqualTo(now);
            assertThat(m.readAt()).isNull();
        });
        String id = day.ownerMessages().getFirst().id();
        mvc.perform(get(path).header("Authorization", auth).param("petId", pet)
                .param("from", date().toString()).param("to", date().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(1));
        mvc.perform(post(path + "/" + date() + "/messages/" + id + "/read").header("Authorization", auth).param("petId", pet))
            .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(0));

        now = START.plus(CYCLE.multipliedBy(2)).minusSeconds(1);
        schedule.tick();
        assertThat(messageCount(user, ROLE, pet)).isEqualTo(1);
        now = now.plusSeconds(1);
        schedule.tick();
        schedule.tick();
        assertThat(messageCount(user, ROLE, pet)).isEqualTo(2);
        assertThat(diaries.day(auth, ROLE, pet, date()).ownerMessages()).singleElement()
                .satisfies(m -> assertThat(m.id()).isNotEqualTo(id));
        assertThat(diaries.calendar(auth, ROLE, pet, date().minusDays(1), date()).unreadCount()).isEqualTo(1);
    }

    @Test void recoveryDeliversOneAndRevokedEligibilityIsRecheckedBeforeWriting() {
        String active = adopt(auth, bird(), START);
        String unbound = adopt(auth, bird(), START);
        String disabledBird = bird(), disabledPet = adopt(auth, disabledBird, START);
        String changedBird = bird(), changedPet = adopt(auth, changedBird, START);
        schedule.tick();
        now = START.plus(Duration.ofHours(53));
        var staleWork = companions.due();
        assertThat(staleWork).contains(new DiaryBook(user, ROLE, unbound), new DiaryBook(user, ROLE, disabledPet),
                new DiaryBook(user, ROLE, changedPet));
        db.update("DELETE FROM bird_binding WHERE id=?", unbound);
        db.update("UPDATE bird SET active=FALSE WHERE id=?", disabledBird);
        db.update("DELETE FROM content_entity WHERE bird_id=?", changedBird);
        staleWork.forEach(companions::deliver);
        schedule.tick();
        assertThat(messageCount(user, ROLE, active)).isEqualTo(1);
        for (String retired : List.of(unbound, disabledPet, changedPet))
            assertThat(messageCount(user, ROLE, retired)).isZero();
        assertThat(diaries.day(auth, ROLE, active, date()).ownerMessages().getFirst().createdAt()).isEqualTo(now);
        now = now.plus(CYCLE).minusSeconds(1);
        schedule.tick();
        assertThat(messageCount(user, ROLE, active)).isOne();
        now = now.plusSeconds(1);
        schedule.tick();
        assertThat(messageCount(user, ROLE, active)).isEqualTo(2);
    }

    @Test void accountsBirdInstancesAndUnadoptedRolesHaveSeparateDeliveryClocks() throws Exception {
        String otherAuth = newAccount(), otherUser = users.userId(otherAuth);
        String sharedBird = bird();
        // Open both unadopted roles first. Adopting one role should suppress only its duplicate virtual delivery.
        Instant start = Instant.now().minus(Duration.ofHours(3));
        now = start;
        schedule.tick();
        String path = "/bird/v1/me/character-diaries/";
        for (String role : List.of(ROLE, OTHER))
            mvc.perform(get(path + role + "/" + date()).header("Authorization", auth)).andExpect(status().isOk());
        now = start.plus(Duration.ofHours(3));
        String first = adopt(auth, sharedBird, now);
        String second = adopt(auth, bird(), now);
        String neighbor = adopt(otherAuth, sharedBird, now);
        schedule.tick();
        now = start.plus(CYCLE);
        schedule.tick();
        assertThat(messageCount(user, ROLE, "")).isZero();
        assertThat(messageCount(user, OTHER, "")).isOne();
        assertThat(messageCount(otherUser, OTHER, "")).isZero();
        for (String pet : List.of(first, second))
            assertThat(messageCount(user, ROLE, pet)).isZero();
        assertThat(messageCount(otherUser, ROLE, neighbor)).isZero();
        now = now.plus(Duration.ofHours(3)).plusSeconds(60);
        schedule.tick();
        for (String pet : List.of(first, second))
            assertThat(messageCount(user, ROLE, pet)).isOne();
        assertThat(messageCount(otherUser, ROLE, neighbor)).isOne();
        String firstMessage = diaries.day(auth, ROLE, first, date()).ownerMessages().getFirst().id();
        diaries.markRead(auth, ROLE, first, date(), firstMessage);
        assertThat(diaries.day(auth, ROLE, second, date()).unreadCount()).isOne();
        assertThat(diaries.day(otherAuth, ROLE, neighbor, date()).unreadCount()).isOne();
        assertThatThrownBy(() -> diaries.day(otherAuth, ROLE, first, date())).hasMessage("PET_NOT_FOUND");
        assertThatThrownBy(() -> diaries.markRead(auth, ROLE, second, date(), firstMessage)).hasMessage("DIARY_MESSAGE_NOT_FOUND");
    }

    @Test void manualMessagesAndScheduledPlanKeepTheirOwnDeliveryAndReadState() {
        schedule.tick();
        var source = date();
        diaries.save(auth, ROLE, null, source, new CharacterDiaryService.Input(
                "owner_text", users.randomKey(16), "明天一起去花市。", null, 0L, true));
        diaries.save(auth, ROLE, null, source, new CharacterDiaryService.Input(
                "owner_message", users.randomKey(16), "手动试读的回信。", null, 1L, null));
        var change = new DiaryPlanService.Change("add", null, source.plusDays(1), "去花市", "eve");
        plans.analyze(auth, ROLE, null, source, new DiaryPlanService.Analysis(1L, List.of(change)));
        String plan = plans.open(auth, ROLE, null).getFirst().id();
        now = START.plus(CYCLE);
        schedule.tick();
        assertThat(plans.due()).contains(plan);
        plans.deliver(plan);
        schedule.tick();
        plans.deliver(plan);
        var day = diaries.day(auth, ROLE, null, source);
        assertThat(day.ownerText()).isEqualTo("明天一起去花市。");
        assertThat(day.ownerMessages()).hasSize(3);
        assertThat(day.ownerMessages()).extracting(CharacterDiaryService.Message::text)
                .contains("手动试读的回信。").anyMatch(t -> t.contains("明天") && t.contains("去花市"));
        assertThat(day.unreadCount()).isEqualTo(3);
        for (var msg : day.ownerMessages()) diaries.markRead(auth, ROLE, null, source, msg.id());
        assertThat(diaries.calendar(auth, ROLE, null, source, source).unreadCount()).isZero();
    }
}
