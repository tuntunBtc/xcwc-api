package com.yanji;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:admindict;MODE=MySQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminDictTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;

    @Test
    void dictTypeAndDataCrudAndSeededDictionariesWork() throws Exception {
        long actor = 880011;
        db.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag,create_time) VALUES(?, 'dict_ops','字典管理员','unused','0','0',CURRENT_TIMESTAMP)", actor);
        db.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,1)", actor);
        String token = "adm_" + "9".repeat(64);
        String auth = "Bearer " + token;
        db.update("INSERT INTO admin_session(token_hash,user_id,expires_at) VALUES(?,?,?)",
            RegistrationService.digest(token), actor, Timestamp.from(Instant.now().plusSeconds(3600)));

        // Unauthenticated blocked
        mvc.perform(get("/admin/v1/system/dict/type/list")).andExpect(status().isUnauthorized());

        // Seeded dict types & data exist
        mvc.perform(get("/admin/v1/system/dict/type/list").header("Authorization", auth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.total").value(3));

        mvc.perform(get("/admin/v1/system/dict/data/type/bird_city_code").header("Authorization", auth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.length()").value(26));

        // Create new dict type
        mvc.perform(post("/admin/v1/system/dict/type").header("Authorization", auth)
            .contentType("application/json")
            .content("{\"dictName\":\"测试标签\",\"dictType\":\"test_tag\",\"status\":\"0\",\"remark\":\"demo\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        // Duplicate dictType rejected
        mvc.perform(post("/admin/v1/system/dict/type").header("Authorization", auth)
            .contentType("application/json")
            .content("{\"dictName\":\"重复\",\"dictType\":\"test_tag\",\"status\":\"0\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(500));

        var listBody = mvc.perform(get("/admin/v1/system/dict/type/list?dictType=test_tag").header("Authorization", auth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows.length()").value(1))
            .andReturn().getResponse().getContentAsString();
        long dictId = json.readTree(listBody).get("rows").get(0).get("dictId").asLong();

        // Add dict data
        mvc.perform(post("/admin/v1/system/dict/data").header("Authorization", auth)
            .contentType("application/json")
            .content("{\"dictType\":\"test_tag\",\"dictLabel\":\"热销\",\"dictValue\":\"hot\",\"dictSort\":1,\"listClass\":\"danger\",\"status\":\"0\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        // Deleting non-empty dict type blocked
        mvc.perform(delete("/admin/v1/system/dict/type/" + dictId).header("Authorization", auth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(500));

        // Fetch data, update, then delete data and type
        var dataBody = mvc.perform(get("/admin/v1/system/dict/data/list?dictType=test_tag").header("Authorization", auth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows.length()").value(1))
            .andReturn().getResponse().getContentAsString();
        long dictCode = json.readTree(dataBody).get("rows").get(0).get("dictCode").asLong();

        mvc.perform(put("/admin/v1/system/dict/data").header("Authorization", auth)
            .contentType("application/json")
            .content("{\"dictCode\":" + dictCode + ",\"dictType\":\"test_tag\",\"dictLabel\":\"爆款\",\"dictValue\":\"hot\",\"dictSort\":2,\"listClass\":\"warning\",\"status\":\"0\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        mvc.perform(delete("/admin/v1/system/dict/data/" + dictCode).header("Authorization", auth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        mvc.perform(delete("/admin/v1/system/dict/type/" + dictId).header("Authorization", auth))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(200));

        // Menu includes 字典管理
        mvc.perform(get("/admin/v1/getRouters").header("Authorization", auth))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("字典管理")));
    }
}
