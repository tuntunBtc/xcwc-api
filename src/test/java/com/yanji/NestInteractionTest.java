package com.yanji;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.Instant;
import java.sql.Timestamp;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:nestactions;MODE=MySQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc @ActiveProfiles("test")
class NestInteractionTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    String admin;
    String adminUrl="/admin/v1/bird/brand-ips/testrole/nest-interactions",liveUrl="/bird/v1/nest-interactions/testrole";
    String video="a".repeat(32),frame="b".repeat(32),bad="c".repeat(32);
    void asset(String id,String mime,int width,long actor) {
        db.update("INSERT INTO public_operational_upload(id,filename,url,mime,width,height,size_bytes,sha256,actor_id,status) VALUES(?,?,?,?,?,1920,5000,?,?,'READY')",
            id,id,"https://assets.test/"+id,mime,width,"1".repeat(64),actor);
    }
    org.springframework.test.web.servlet.ResultActions save(long version,String action) throws Exception {
        return mvc.perform(put(adminUrl).header("Authorization",admin).contentType("application/json")
            .content("{\"expectedVersion\":"+version+",\"actions\":["+action+"]}"));
    }
    @Test void draftsArePrivateAndAtomicAndUseVerifiedMediaMetadata() throws Exception {
        long actor=963281;
        db.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag,create_time) VALUES(?, 'nest_ops','ops','unused','0','0',CURRENT_TIMESTAMP)",actor);
        db.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,1)",actor);
        String token="adm_"+"1".repeat(64);admin="Bearer "+token;
        db.update("INSERT INTO admin_session(token_hash,user_id,expires_at) VALUES(?,?,?)",RegistrationService.digest(token),actor,Timestamp.from(Instant.now().plusSeconds(3600)));
        String role="{\"characters\":[{\"id\":\"testrole\"}]}";
        db.update("UPDATE content_workspace SET draft=?,published_id='testrel' WHERE id=1",role);
        db.update("INSERT INTO content_release(id,workspace_version,payload,actor_id,created_at) VALUES('testrel',1,?,?,CURRENT_TIMESTAMP)",role,actor);
        asset(video,"video/mp4",1080,actor);asset(frame,"image/png",1080,actor);asset(bad,"image/png",100,actor);
        String backgrounds=adminUrl.replace("nest-interactions","background-candidates");
        String images="{\"expectedVersion\":0,\"imageIds\":[\""+frame+"\",\""+bad+"\"]}";
        mvc.perform(put(backgrounds).header("Authorization",admin).contentType("application/json").content(images.replace(frame,video))).andExpect(status().isBadRequest());
        mvc.perform(put(backgrounds).header("Authorization",admin).contentType("application/json").content(images)).andExpect(status().isOk());
        mvc.perform(put(backgrounds).header("Authorization",admin).contentType("application/json").content(images)).andExpect(status().isConflict());
        mvc.perform(get("/bird/v1/background-candidates/testrole")).andExpect(jsonPath("$.images[1].imageId").value(bad));
        mvc.perform(get("/bird/v1/background-candidates/other")).andExpect(jsonPath("$.images.length()").value(0));
        String awake="""
            {"actionCode":"awake_idle","name":"清醒待机","group":"daily","sound":true,"enabled":true,"videoId":"%s","firstFrameId":"%s","lastFrameId":"%s"}
            """.formatted(video,frame,frame);
        String doze="""
            {"actionCode":"fall_asleep","name":"趴下入睡","group":"daily","sound":true,"enabled":true,"videoId":"%s","firstFrameId":"%s","lastFrameId":"%s"}
            """.formatted(video,frame,frame);
        String action="""
            {"actionCode":"eat","name":"吃饭","group":"food","sound":false,"enabled":true,"videoId":"%s","firstFrameId":"%s","lastFrameId":"%s","videoUrl":"https://spoof.test/untrusted"}
            """.formatted(video,frame,frame);
        mvc.perform(get(adminUrl)).andExpect(status().isUnauthorized());
        mvc.perform(get(adminUrl).header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));
        save(0,action.replace(frame,bad)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NEST_FRAME_DIMENSIONS_INVALID"));
        save(0,action.replace(video,"d".repeat(32))).andExpect(status().isBadRequest());
        save(0,action).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.actions[0].videoUrl").value("https://assets.test/"+video));
        mvc.perform(get(liveUrl)).andExpect(status().isNotFound());
        save(0,action).andExpect(status().isConflict());
        mvc.perform(post(adminUrl+"/publish").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":1}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NEST_AWAKE_IDLE_REQUIRED"));
        save(1,awake+","+doze).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        mvc.perform(post(adminUrl+"/publish").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":2}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NEST_SLEEP_COMBO_INCOMPLETE"));
        save(2,awake+","+action).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
        mvc.perform(post(adminUrl+"/publish").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":3}")).andExpect(status().isOk());
        mvc.perform(get(liveUrl)).andExpect(status().isOk()).andExpect(jsonPath("$.actions[1].videoCode").value("vid_"+"1".repeat(64)));
        save(3,action.replace("true","false")).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4));
        mvc.perform(get(liveUrl)).andExpect(jsonPath("$.actions[0].enabled").value(true));
        mvc.perform(post(adminUrl+"/publish").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":4}")).andExpect(status().isOk());
        mvc.perform(get(liveUrl)).andExpect(jsonPath("$.actions.length()").value(0)).andExpect(jsonPath("$.version").value(4));

        // P1-3: explicit trigger mapping validation, persistence, and live exposure
        String customFull="""
            {"actionCode":"emotion-71177029015d407ba748cb2b547a23d5","name":"吃饱喝足","group":"emotion","sound":true,"enabled":true,"videoId":"%s","firstFrameId":"%s","lastFrameId":"%s","triggers":["feed","water"]}
            """.formatted(video,frame,frame);
        String dupTrigger=action.replace("\"sound\":false","\"sound\":false,\"triggers\":[\"feed\"]");
        String badTrigger=action.replace("\"sound\":false","\"sound\":false,\"triggers\":[\"unknown_trigger\"]");
        save(4,awake+","+customFull+","+dupTrigger).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NEST_TRIGGER_INVALID"));
        save(4,awake+","+badTrigger).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("NEST_TRIGGER_INVALID"));
        save(4,awake+","+customFull).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(5))
            .andExpect(jsonPath("$.actions[1].triggers[0]").value("feed"))
            .andExpect(jsonPath("$.actions[1].triggers[1]").value("water"));
        mvc.perform(post(adminUrl+"/publish").header("Authorization",admin).contentType("application/json").content("{\"expectedVersion\":5}")).andExpect(status().isOk());
        mvc.perform(get(liveUrl)).andExpect(status().isOk())
            .andExpect(jsonPath("$.actions[1].triggers[0]").value("feed"))
            .andExpect(jsonPath("$.actions[1].triggers[1]").value("water"));

        // P1-2: history snapshots recorded on publish & restore-to-draft keeps live untouched
        var historyResp=mvc.perform(get(adminUrl+"/history").header("Authorization",admin))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].version").value(5))
            .andExpect(jsonPath("$[2].version").value(3))
            .andReturn().getResponse().getContentAsString();
        var historyTree=new com.fasterxml.jackson.databind.ObjectMapper().readTree(historyResp);
        long v3HistoryId=historyTree.get(2).get("id").asLong();
        mvc.perform(post(adminUrl+"/restore").header("Authorization",admin).contentType("application/json")
            .content("{\"expectedVersion\":5,\"historyId\":"+v3HistoryId+"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(6))
            .andExpect(jsonPath("$.publishedVersion").value(5))
            .andExpect(jsonPath("$.actions[1].actionCode").value("eat"));
        mvc.perform(get(liveUrl)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(5));
    }
}
