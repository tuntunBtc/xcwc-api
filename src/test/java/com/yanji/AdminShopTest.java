package com.yanji;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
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

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:adminshop;MODE=MySQL;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminShopTest {
    private static final String ADMIN = "/admin/v1/bird/shop/products";
    private static final String PUBLIC = "/bird/v1/shop/products";
    private static final String ID = "managed-osmanthus";
    private static final String IMAGE = "https://assets.xinchengip.com/bird/v1/oss/uploads/" + "a".repeat(32) + ".webp";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;

    private String auth(long user, long role) {
        String token = "adm_" + String.format("%064x", user);
        db.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag,create_time) VALUES(?, ?, '商城测试', 'unused', '0', '0', CURRENT_TIMESTAMP)",
            user, "shop" + user);
        db.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)", user, role);
        db.update("INSERT INTO admin_session(token_hash,user_id,expires_at) VALUES(?,?,?)", RegistrationService.digest(token),
            user, Timestamp.from(Instant.now().plusSeconds(3600)));
        return "Bearer " + token;
    }

    private String write(String id, int version, boolean enabled) {
        return """
            {"id":"%s","title":"桂花毛绒测试","cityCode":"SHAOXING","description":"测试商品描述","price":89.50,
             "coverImageUrl":"%s","detailImageUrl":"%s","purchaseUrl":"https://item.taobao.com/item.htm?id=123",
             "sales":25,"stock":0,"sortOrder":8,"enabled":%s,"expectedVersion":%s}
            """.formatted(id, IMAGE, IMAGE, enabled, version);
    }

    private JsonNode parse(org.springframework.test.web.servlet.ResultActions response) throws Exception {
        return mapper.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    @Test void adminCatalogAndPublicStorefrontShareWritesAndPreserveAssets() throws Exception {
        String editor = auth(973100, 2);
        String reader = auth(973101, 4);
        mvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/v1/getRouters").header("Authorization", reader))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data[1].children[0].meta.title").value("商品管理"));
        mvc.perform(get(ADMIN).header("Authorization", reader))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(17))
            .andExpect(jsonPath("$.cities.length()").value(5))
            .andExpect(jsonPath("$.cities[4].code").value("LUOYANG"));
        mvc.perform(post(ADMIN).header("Authorization", reader).contentType("application/json").content(write(ID, 0, true)))
            .andExpect(status().isForbidden());
        mvc.perform(post(ADMIN).header("Authorization", editor).contentType("application/json").content(write(ID, 0, true)))
            .andExpect(status().isCreated()).andExpect(header().string("Location", ADMIN + "/" + ID))
            .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.cityName").value("绍兴"));
        mvc.perform(get(ADMIN).header("Authorization", reader).param("q", "桂花毛绒").param("city", "SHAOXING"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(ID));
        mvc.perform(get(ADMIN + "/" + ID).header("Authorization", reader))
            .andExpect(status().isOk()).andExpect(jsonPath("$.sales").value(25)).andExpect(jsonPath("$.stock").value(0));
        mvc.perform(get(PUBLIC).param("city","SHAOXING").param("pageSize","100"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(ID))
            .andExpect(jsonPath("$.items[0].cityCode").value("shaoxing")).andExpect(jsonPath("$.items[0].cityKey").value("SHAOXING"));
        mvc.perform(get(PUBLIC + "/" + ID)).andExpect(status().isOk()).andExpect(jsonPath("$.description").value("测试商品描述"))
            .andExpect(jsonPath("$.price").value(89.5)).andExpect(jsonPath("$.purchaseUrl").value("https://item.taobao.com/item.htm?id=123"))
            .andExpect(jsonPath("$.coverImageUrl").value(IMAGE));
        mvc.perform(put(ADMIN + "/" + ID).header("Authorization", editor).contentType("application/json").content(write(ID, 0, false)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_VERSION_CONFLICT"));
        mvc.perform(put(ADMIN + "/" + ID).header("Authorization", editor).contentType("application/json").content(write(ID, 1, false)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(get(PUBLIC + "/" + ID)).andExpect(status().isNotFound());
        mvc.perform(get(ADMIN).header("Authorization", reader).param("status","disabled"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(ID));
        mvc.perform(delete(ADMIN + "/" + ID).header("Authorization", editor).param("expectedVersion","2")).andExpect(status().isNoContent());
        mvc.perform(get(ADMIN + "/" + ID).header("Authorization", editor)).andExpect(status().isNotFound());
        mvc.perform(post(ADMIN).header("Authorization", editor).contentType("application/json").content(write(ID, 0, true)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_PRODUCT_DUPLICATE"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE oper_param=? AND title LIKE 'SHOP_PRODUCT_%'",Integer.class, ID))
            .isEqualTo(3);
    }

    @Test void baselineCanBeEditedWithoutChangingStableIdOrCropping() throws Exception {
        String editor = auth(973102, 2);
        String id = "suzhou-fengyin";
        JsonNode before = parse(mvc.perform(get(PUBLIC + "/" + id)).andExpect(status().isOk()));
        mvc.perform(get(ADMIN + "/" + id).header("Authorization", editor))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.sales").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.stock").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(put(ADMIN + "/" + id).header("Authorization", editor).contentType("application/json")
                    .content(write(id, 0, true).replace("\"stock\":0","\"stock\":-1")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SHOP_PRODUCT"));
        mvc.perform(put(ADMIN + "/" + id).header("Authorization", editor).contentType("application/json")
                    .content(write(id, 0, true).replace("\"sales\":25","\"sales\":25.5")))
            .andExpect(status().isBadRequest());
        mvc.perform(put(ADMIN + "/" + id).header("Authorization", editor).contentType("application/json")
                    .content(write(id, 0, true).replace(IMAGE,"https://api.xinchengip.com/bird/v1/checkins/private.jpg")))
            .andExpect(status().isBadRequest());
        mvc.perform(put(ADMIN + "/" + id).header("Authorization", editor).contentType("application/json").content(write(id, 0, true)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        JsonNode after = parse(mvc.perform(get(PUBLIC + "/" + id)).andExpect(status().isOk()));
        for (String field : new String[]{"id","remark","coverCrop","detailCrop","cartHotspot","closeHotspot"}) {
            assertThat(after.get(field)).as(field).isEqualTo(before.get(field));
        }
        assertThat(after.path("cityKey").asText()).isEqualTo("SHAOXING");
        assertThat(after.path("coverImageUrl").asText()).isEqualTo(IMAGE);
    }
}
