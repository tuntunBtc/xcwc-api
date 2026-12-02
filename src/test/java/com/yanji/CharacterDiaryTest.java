package com.yanji;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CharacterDiaryTest {
    private static final String A = "8e70ab18e3505cf7b7f5eab41c17c8f8";
    private static final String B = "7593cb6486314e6baa8186fc430f3ca1";
    private static final LocalDate DATE = LocalDate.now(PetDiaryService.BUSINESS_ZONE).minusDays(4);
    @Autowired CharacterDiaryService diaries;
    @Autowired RegistrationService users;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean ContentService content;
    private String auth;
    @BeforeEach void setup() throws Exception {
        auth = account();
        when(content.published()).thenReturn(json.readTree("{\"characters\":[{\"id\":\"" + A +
                "\"},{\"id\":\"" + B + "\"}]}"));
    }
    private String account() {
        return "Bearer " + users.register("diary_" + users.randomKey(6), "test-password-1234").token();
    }
    private CharacterDiaryService.Input entry(String kind, String text, String letter, Long rev) {
        return new CharacterDiaryService.Input(kind, users.randomKey(16), text, letter, rev, null);
    }

    @Test void notebookWorksWithoutAnyPetAndReadStatesArePrivate() throws Exception {
        String root = "/bird/v1/me/character-diaries/" + A;
        mvc.perform(get(root + "/" + DATE)).andExpect(status().isUnauthorized());
        mvc.perform(get(root + "/" + DATE).header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text").value(""))
                .andExpect(jsonPath("$.ownerRevision").value(0));
        assertThat(diaries.calendar(auth,A,null,DATE,DATE).days()).isEmpty();

        diaries.save(auth,A,null,DATE,entry("bird_line","今天在想你。",null,null));
        diaries.save(auth,A,null,DATE,entry("bird_line","又见面啦。",null,null));
        var letter = diaries.save(auth,A,null,DATE,entry("letter","在呢。",null,null)).letters().getFirst();
        assertThat(letter.reply()).isNull();
        assertThat(diaries.day(auth,A,null,DATE).unreadCount()).isZero();
        diaries.save(auth,A,null,DATE,entry("reply","啾，我读到啦。",letter.id(),null));
        var save = entry("owner_text","下雨了。",null,0L);
        mvc.perform(post(root + "/" + DATE + "/entries").header("Authorization", auth)
                .contentType("application/json").content(json.writeValueAsBytes(save)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ownerRevision").value(1));
        var day = diaries.save(auth,A,null,DATE,entry("owner_message","雨声真好听。",null,1L));
        assertThat(day.ownerText()).isEqualTo("下雨了。");
        assertThat(day.text()).isEqualTo("今天在想你。\n又见面啦。");
        String message = day.ownerMessages().getFirst().id();
        var calendar = diaries.calendar(auth,A,null,DATE.plusDays(1),DATE.plusDays(2));
        assertThat(calendar.days()).isEmpty();
        assertThat(calendar.unreadCount()).isEqualTo(2);
        assertThat(calendar.unreadDate()).isEqualTo(DATE);
        assertThat(diaries.calendar(auth,A,null,DATE,DATE).days().getFirst().unreadCount()).isEqualTo(2);
        assertThat(diaries.day(account(),A,null,DATE).text()).isEmpty();
        assertThat(diaries.day(auth,B,null,DATE).ownerMessages()).isEmpty();
        assertThatThrownBy(() -> diaries.markRead(auth,B,null,DATE,message)).hasMessage("DIARY_MESSAGE_NOT_FOUND");
        assertThatThrownBy(() -> diaries.markRead(account(),A,null,DATE,message)).hasMessage("DIARY_MESSAGE_NOT_FOUND");

        mvc.perform(post(root + "/" + DATE + "/messages/" + letter.id() + "/read").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unreadCount").value(1));
        String read = diaries.markRead(auth,A,null,DATE,message).ownerMessages().getFirst().readAt().toString();
        assertThat(diaries.markRead(auth,A,null,DATE,message).ownerMessages().getFirst().readAt().toString()).isEqualTo(read);
        assertThat(diaries.calendar(auth,A,null,DATE,DATE).unreadDate()).isNull();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM bird_binding WHERE user_id=?", Integer.class, users.userId(auth))).isZero();
    }

    @Test void retriesCannotDuplicateOverwriteAnotherRevisionOrCrossReply() throws Exception {
        var first = entry("owner_text","我的记录",null,0L);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var worker = (java.util.concurrent.Callable<Long>) () -> {
                start.await();
                return diaries.save(auth,A,null,DATE,first).ownerRevision();
            };
            var one = pool.submit(worker);
            var two = pool.submit(worker);
            start.countDown();
            assertThat(one.get(10,TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(two.get(10,TimeUnit.SECONDS)).isEqualTo(1);
        }
        assertThatThrownBy(() -> diaries.save(auth,A,null,DATE.plusDays(1),first)).hasMessage("IDEMPOTENCY_CONFLICT");
        assertThatThrownBy(() -> diaries.save(auth,A,null,DATE,entry("owner_text","覆盖旧稿",null,0L))).hasMessage("OWNER_REVISION_CONFLICT");
        assertThatThrownBy(() -> diaries.save(auth,A,null,DATE,entry("owner_message","旧稿留言",null,0L))).hasMessage("OWNER_REVISION_CONFLICT");
        assertThatThrownBy(() -> diaries.save(auth,B,null,DATE,entry("owner_message","没有原稿",null,0L))).hasMessage("OWNER_DIARY_EMPTY");
        var letter = diaries.save(auth,A,null,DATE,entry("letter","你好",null,null)).letters().getFirst();
        assertThatThrownBy(() -> diaries.save(auth,B,null,DATE,entry("reply","错角色",letter.id(),null))).hasMessage("DIARY_LETTER_NOT_FOUND");
        diaries.save(auth,A,null,DATE,entry("reply","你好呀",letter.id(),null));
        assertThatThrownBy(() -> diaries.save(auth,A,null,DATE,entry("reply","重复回信",letter.id(),null))).hasMessage("LETTER_ALREADY_REPLIED");
        assertThatThrownBy(() -> diaries.markRead(auth,A,null,DATE.plusDays(1),letter.id())).hasMessage("DIARY_MESSAGE_NOT_FOUND");
    }
}
