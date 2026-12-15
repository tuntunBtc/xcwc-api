package com.yanji;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:diary_plan;MODE=MySQL;DB_CLOSE_DELAY=-1}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DiaryPlanTest {
    static final String ROLE="8e70ab18e3505cf7b7f5eab41c17c8f8";
    static final String OTHER="7593cb6486314e6baa8186fc430f3ca1";
    static final LocalDate START=LocalDate.parse("2026-12-02");
    static final LocalDate BBQ=START.plusDays(3);
    @Autowired DiaryPlanService plans;
    @Autowired CharacterDiaryService diaries;
    @Autowired CloudPetService pets;
    @Autowired RegistrationService users;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @MockitoBean ContentService content;
    @MockitoBean Clock clock;
    Instant now;
    String auth;

    @BeforeEach void setup() throws Exception {
        at(START,12);
        when(clock.instant()).thenAnswer(i->now);
        when(content.published()).thenReturn(json.readTree("{\"characters\":[{\"id\":\""+ROLE+"\"},{\"id\":\""+OTHER+"\"}]}"));
        auth=account();
    }
    String account() { return "Bearer "+users.register("diary_"+users.randomKey(6),"isolated-test-password").token(); }
    void at(LocalDate day,int hour) { now=day.atTime(hour,0).atZone(PetDiaryService.BUSINESS_ZONE).toInstant(); }
    String adopt(String name) {
        String bird=users.provision().id();
        db.update("INSERT INTO content_entity(bird_id,character_id) VALUES(?,?)",bird,ROLE);
        return (String)((Map<?,?>)pets.adopt(auth,new CloudPetService.Adoption(users.randomKey(16),bird,name)).get("pet")).get("petId");
    }
    CharacterDiaryService.Day text(String pet,LocalDate source,long rev,String text,Boolean consent) {
        return diaries.save(auth,ROLE,pet,source,new CharacterDiaryService.Input("owner_text",users.randomKey(16),text,null,rev,consent));
    }
    void analyze(String pet,LocalDate source,long revision,DiaryPlanService.Change... changes) {
        plans.analyze(auth,ROLE,pet,source,new DiaryPlanService.Analysis(revision,List.of(changes)));
    }
    DiaryPlanService.Change add(LocalDate date,String description,String timing) {
        return new DiaryPlanService.Change("add",null,date,description,timing);
    }
    DiaryPlanService.OpenPlan only(String pet) {return plans.open(auth,ROLE,pet).getFirst();}
    String create(String pet,LocalDate event,String timing) {
        text(pet,START,0,"我们约好去烧烤。",true);
        analyze(pet,START,1,add(event,"去烧烤",timing));
        return only(pet).id();
    }

    @Test void eachPhysicalPetAndTheUnadoptedRoleHaveSeparateBooks() {
        String a=adopt("桂一"), b=adopt("桂二"), stranger=account();
        var input=new CharacterDiaryService.Input("bird_line","same-key","桂一的一天",null,null,null);
        diaries.save(auth,ROLE,a,START,input);
        assertThat(diaries.day(auth,ROLE,b,START).text()).isEmpty();
        assertThat(diaries.day(auth,ROLE,null,START).text()).isEmpty();
        assertThatThrownBy(()->diaries.day(stranger,ROLE,a,START)).hasMessage("PET_NOT_FOUND");
        assertThatThrownBy(()->diaries.day(auth,OTHER,a,START)).hasMessage("PET_NOT_FOUND");
        var other=new CharacterDiaryService.Input("bird_line","same-key","桂二的一天",null,null,null);
        diaries.save(auth,ROLE,b,START,other);
        diaries.save(auth,ROLE,null,START,other);
        assertThat(diaries.day(auth,ROLE,a,START).text()).isEqualTo("桂一的一天");
        String plan=create(a,BBQ,"eve");
        assertThat(plans.open(auth,ROLE,b)).isEmpty();
        assertThat(plans.open(auth,ROLE,null)).isEmpty();
        assertThatThrownBy(()->plans.open(stranger,ROLE,a)).hasMessage("PET_NOT_FOUND");
        text(b,START,0,"取消行程",true);
        assertThatThrownBy(()->analyze(b,START,1,new DiaryPlanService.Change("cancel",plan,null,null,null))).hasMessage("DIARY_PLAN_NOT_FOUND");
        db.update("UPDATE pet_state SET mood_date=?,feed_count=1,water_count=0,pet_count=0,clean_count=0 WHERE binding_id=?",START,a);
        assertThat(diaries.day(auth,ROLE,a,START).activities()).extracting(PetDiaryService.Activity::text).containsExactly("我吃了主人送来的食物");
        assertThat(diaries.day(auth,ROLE,b,START).activities()).isEmpty();
        assertThat(diaries.day(auth,ROLE,a,START.minusDays(1)).activities()).isEmpty();
    }

    @Test void aVerifiedRevisionSchedulesExactlyOneUnreadLetterWithoutOpeningTheDiary() throws Exception {
        String plan=create(null,BBQ,null);
        assertThat(plans.pending(auth,ROLE,null)).isEmpty();
        analyze(null,START,1,add(BBQ,"去烧烤",null));
        at(BBQ.minusDays(1),19);
        assertThat(plans.due()).doesNotContain(plan);
        at(BBQ.minusDays(1),20);
        assertThat(plans.due()).contains(plan);
        var start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->{start.await();plans.deliver(plan);return true;});
            var two=pool.submit(()->{start.await();plans.deliver(plan);return true;});
            start.countDown();
            assertThat(one.get(10,TimeUnit.SECONDS)).isTrue();
            assertThat(two.get(10,TimeUnit.SECONDS)).isTrue();
        }
        var delivered=BBQ.minusDays(1);
        var day=diaries.day(auth,ROLE,null,delivered);
        assertThat(day.ownerMessages()).singleElement().satisfies(m->assertThat(m.text()).contains("明天","去烧烤"));
        assertThat(diaries.calendar(auth,ROLE,null,START,delivered).unreadCount()).isEqualTo(1);
        assertThat(diaries.day(account(),ROLE,null,delivered).ownerMessages()).isEmpty();
        diaries.markRead(auth,ROLE,null,delivered,day.ownerMessages().getFirst().id());
        assertThat(diaries.calendar(auth,ROLE,null,START,delivered).unreadCount()).isZero();
        assertThat(plans.open(auth,ROLE,null)).isEmpty();
    }

    @Test void editingOrCancellingAcrossDaysRetractsOnlyThatSource() {
        String plan=create(null,BBQ,null);
        at(START.plusDays(1),12);
        var editDay=START.plusDays(1);
        var change=new DiaryPlanService.Change("reschedule",plan,BBQ.plusDays(2),null,"day");
        text(null,editDay,0,"烧烤改到后天之后。",true);
        analyze(null,editDay,1,change);
        assertThat(only(null).eventDate()).isEqualTo(BBQ.plusDays(2));
        text(null,editDay,1,"烧烤取消啦。",true);
        assertThat(only(null).eventDate()).isEqualTo(BBQ);
        // Reverted dates can become due while the edited text is being parsed.
        at(BBQ.minusDays(1),21);
        assertThat(plans.due()).doesNotContain(plan);
        plans.deliver(plan);
        assertThat(diaries.day(auth,ROLE,null,BBQ.minusDays(1)).ownerMessages()).isEmpty();
        assertThat(plans.pending(auth,ROLE,null)).singleElement().satisfies(p->assertThat(p.ownerRevision()).isEqualTo(2));
        assertThatThrownBy(()->analyze(null,editDay,1,change)).hasMessage("OWNER_REVISION_CONFLICT");
        analyze(null,editDay,2,new DiaryPlanService.Change("cancel",plan,null,null,null));
        assertThat(plans.open(auth,ROLE,null)).isEmpty();
        text(null,editDay,2,"今天看到一朵花。",true);
        analyze(null,editDay,3);
        assertThat(only(null).id()).isEqualTo(plan);
        text(null,START,1,"原约定也取消了。",true);
        analyze(null,START,2);
        assertThat(plans.open(auth,ROLE,null)).isEmpty();
        at(BBQ,10);
        plans.deliver(plan);
        assertThat(diaries.day(auth,ROLE,null,BBQ).ownerMessages()).isEmpty();
    }

    @Test void signedInClientCanResolveOnlyItsSelectedNotebooksPendingAnalysis() throws Exception {
        String a=adopt("桂一"), b=adopt("桂二");
        String url="/bird/v1/me/character-diaries/"+ROLE;
        var text=new CharacterDiaryService.Input("owner_text",users.randomKey(16),"约好去烧烤",null,0L,true);
        mvc.perform(post(url+"/"+START+"/entries").queryParam("petId",a).header("Authorization",auth)
            .contentType("application/json").content(json.writeValueAsBytes(text)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.plansPending").value(true));
        mvc.perform(get(url+"/plans/pending").queryParam("petId",b).header("Authorization",auth))
            .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(url+"/plans/pending").queryParam("petId",a).header("Authorization",auth))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].sourceDate").value(START.toString()))
            .andExpect(jsonPath("$[0].ownerRevision").value(1)).andExpect(jsonPath("$[0].ownerText").value("约好去烧烤"));
        mvc.perform(post(url+"/"+START+"/plans").queryParam("petId",a).header("Authorization",auth)
            .contentType("application/json").content(json.writeValueAsBytes(new DiaryPlanService.Analysis(1L,List.of(add(BBQ,"去烧烤","eve"))))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.applied").value(true));
        mvc.perform(get(url+"/plans").queryParam("petId",a).header("Authorization",auth))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].eventDate").value(BBQ.toString()));
        mvc.perform(get(url+"/plans").queryParam("petId",b).header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(url+"/plans").queryParam("petId",a)).andExpect(status().isUnauthorized());
    }

    @Test void legacyTextDoesNotQueueAndOverdueEventsDoNotSend() {
        text(null,START,0,"旧记录",null);
        assertThat(plans.pending(auth,ROLE,null)).isEmpty();
        assertThat(diaries.day(auth,ROLE,null,START).plansPending()).isFalse();
        text(null,START,1,"今天去烧烤",true);
        assertThat(diaries.day(auth,ROLE,null,START).plansPending()).isTrue();
        analyze(null,START,2,add(START,"去烧烤","eve"),add(BBQ,"去公园","day"));
        var open=plans.open(auth,ROLE,null);
        String sameDay=open.get(0).id(),late=open.get(1).id();
        plans.deliver(sameDay);
        assertThat(diaries.day(auth,ROLE,null,START).ownerMessages()).singleElement().satisfies(m->assertThat(m.text()).contains("今天"));
        at(BBQ,8);
        assertThat(plans.due()).doesNotContain(late);
        at(BBQ.plusDays(1),11);
        plans.deliver(late);
        assertThat(diaries.day(auth,ROLE,null,BBQ.plusDays(1)).ownerMessages()).isEmpty();
        assertThat(plans.due()).doesNotContain(late);
    }
}
