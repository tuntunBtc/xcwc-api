package com.yanji;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:adminshop;MODE=MySQL;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminShopTest {
    private static final String ADMIN = "/admin/v1/bird/shop/products";
    private static final String PUBLIC = "/bird/v1/shop/products";
    private static final String ID = "managed-osmanthus";
    private static final String IMAGE = "https://assets.xinchengip.com/bird/v1/oss/uploads/" + "a".repeat(32) + ".webp";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;

    @DynamicPropertySource
    static void externalCatalog(DynamicPropertyRegistry properties) throws IOException {
        var mapper = new ObjectMapper();
        try (var stream = AdminShopTest.class.getResourceAsStream("/shop/catalog.json")) {
            var catalog = (ObjectNode) mapper.readTree(stream);
            var items = (ArrayNode) catalog.get("products");
            for (int index = items.size() - 1; index >= 0; index--) {
                var item = (ObjectNode) items.get(index);
                switch (item.path("id").asText()) {
                    case "suzhou-30903" -> items.remove(index);
                    case "hangzhou-xihu" -> {
                        item.putNull("purchaseUrl");
                        item.remove("ipCode");
                        item.put("price", 83);
                        item.put("sortOrder", 88);
                    }
                    case "hangzhou-guihua" -> item.putNull("ipCode");
                    default -> { }
                }
            }
            var file = Files.createTempFile("xcwh-test-external-shop-", ".json");
            file.toFile().deleteOnExit();
            mapper.writeValue(file.toFile(), catalog);
            properties.add("app.shop.catalog-file", file::toString);
        }
    }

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
             "originalPrice":109.00,"badge":"限量新品","spec":"高约 15cm · 亲肤短毛绒","galleryImages":["%s"],"ipCode":"SHAOXING-GUIHUA",
             "coverImageUrl":"%s","detailImageUrl":"%s","purchaseUrl":"https://item.taobao.com/item.htm?id=123",
             "sales":25,"stock":0,"sortOrder":8,"enabled":%s,"expectedVersion":%s}
            """.formatted(id, IMAGE, IMAGE, IMAGE, enabled, version);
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
        mvc.perform(post("/admin/v1/bird/brand-ips").header("Authorization", editor).contentType("application/json")
            .content("{\"name\":\"商城测试角色\",\"city\":\"杭州\",\"code\":\"HANGZHOU-SHOP-TEST\"}"))
            .andExpect(status().isCreated());
        mvc.perform(get(ADMIN).header("Authorization", reader))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(17))
            .andExpect(jsonPath("$.cities[?(@.code == 'NINGBO')].name").value(org.hamcrest.Matchers.contains("宁波")))
            .andExpect(jsonPath("$.cities[4].code").value("LUOYANG"))
            .andExpect(jsonPath("$.ipCodes[?(@.code == 'HANGZHOU-SHOP-TEST')].cityCode")
                .value(org.hamcrest.Matchers.contains("HANGZHOU")));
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
            .andExpect(jsonPath("$.items[0].cityCode").value("shaoxing"))
            .andExpect(jsonPath("$.items[0].cityKey").value("SHAOXING"))
            .andExpect(jsonPath("$.items[0].originalPrice").value(109.0))
            .andExpect(jsonPath("$.items[0].badge").value("限量新品"))
            .andExpect(jsonPath("$.items[0].spec").value("高约 15cm · 亲肤短毛绒"))
            .andExpect(jsonPath("$.items[0].galleryImages[0]").value(IMAGE))
            .andExpect(jsonPath("$.items[0].ipCode").value("SHAOXING-GUIHUA"));
        mvc.perform(get(PUBLIC + "/" + ID)).andExpect(status().isOk()).andExpect(jsonPath("$.description").value("测试商品描述"))
            .andExpect(jsonPath("$.price").value(89.5)).andExpect(jsonPath("$.purchaseUrl").value("https://item.taobao.com/item.htm?id=123"))
            .andExpect(jsonPath("$.coverImageUrl").value(IMAGE));
        mvc.perform(put(ADMIN + "/" + ID).header("Authorization", editor).contentType("application/json").content(write(ID, 0, false)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_VERSION_CONFLICT"));
        mvc.perform(put(ADMIN + "/" + ID).header("Authorization", editor).contentType("application/json").content(write(ID, 1, false)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.enabled").value(false));
        mvc.perform(get(PUBLIC + "/" + ID)).andExpect(status().isNotFound());
        mvc.perform(get(ADMIN).header("Authorization", reader).param("status","disabled").param("q",ID))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(ID));
        mvc.perform(delete(ADMIN + "/" + ID).header("Authorization", editor).param("expectedVersion","2")).andExpect(status().isNoContent());
        mvc.perform(get(ADMIN + "/" + ID).header("Authorization", editor)).andExpect(status().isNotFound());
        mvc.perform(post(ADMIN).header("Authorization", editor).contentType("application/json").content(write(ID, 0, true)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_PRODUCT_DUPLICATE"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE oper_param=? AND title LIKE 'SHOP_PRODUCT_%'",Integer.class, ID))
            .isEqualTo(3);
        var newDefault = (ObjectNode) mapper.readTree(write("", 0, true));
        newDefault.remove("enabled");
        var autoId = parse(mvc.perform(post(ADMIN).header("Authorization", editor).contentType("application/json").content(newDefault.toString()))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(org.hamcrest.Matchers.startsWith("prd_")))
            .andExpect(jsonPath("$.enabled").value(false))
            .andExpect(jsonPath("$.ipCode").value("SHAOXING-GUIHUA"))).path("id").asText();
        mvc.perform(get(PUBLIC + "/" + autoId)).andExpect(status().isNotFound());
    }

    @Test void baselinePreservesCropUntilMediaIsReplaced() throws Exception {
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
        var sameImages = (ObjectNode) mapper.readTree(write(id, 0, true));
        sameImages.put("coverImageUrl", before.path("coverImageUrl").asText());
        sameImages.put("detailImageUrl", before.path("detailImageUrl").asText());
        mvc.perform(put(ADMIN + "/" + id).header("Authorization", editor).contentType("application/json")
                    .content(mapper.writeValueAsString(sameImages)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        JsonNode after = parse(mvc.perform(get(PUBLIC + "/" + id)).andExpect(status().isOk()));
        for (String field : new String[]{"id","remark","coverCrop","detailCrop","cartHotspot","closeHotspot"}) {
            assertThat(after.get(field)).as(field).isEqualTo(before.get(field));
        }
        assertThat(after.path("cityCode").asText()).isEqualTo("shaoxing");
        assertThat(after.path("cityKey").asText()).isEqualTo("SHAOXING");
        assertThat(after.path("ipCode").asText()).isEqualTo("SHAOXING-GUIHUA");
        mvc.perform(put(ADMIN + "/" + id).header("Authorization", editor).contentType("application/json").content(write(id, 1, true)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        JsonNode replaced = parse(mvc.perform(get(PUBLIC + "/" + id)).andExpect(status().isOk()));
        assertThat(replaced.path("coverImageUrl").asText()).isEqualTo(IMAGE);
        assertThat(replaced.path("detailImageUrl").asText()).isEqualTo(IMAGE);
        assertThat(replaced.get("coverCrop")).isEqualTo(mapper.valueToTree(ShopCatalogService.crop(null)));
        assertThat(replaced.get("detailCrop")).isEqualTo(mapper.valueToTree(ShopCatalogService.crop(null)));
        assertThat(replaced.get("cartHotspot")).isEqualTo(mapper.valueToTree(ShopCatalogService.hotspot(null)));
        assertThat(replaced.get("closeHotspot")).isEqualTo(mapper.valueToTree(ShopCatalogService.closeHotspot(null)));
    }

    @Test void externalOmissionShowsInAdminButStaysUnlistedUntilExplicitlyEnabled() throws Exception {
        String editor = auth(973103, 2);
        String missing = "suzhou-30903";
        mvc.perform(get(ADMIN).header("Authorization", editor))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(17));
        mvc.perform(get(PUBLIC).param("pageSize", "100")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(16));
        mvc.perform(get(PUBLIC + "/" + missing)).andExpect(status().isNotFound());
        mvc.perform(get(PUBLIC + "/hangzhou-xihu")).andExpect(status().isOk())
            .andExpect(jsonPath("$.purchaseUrl").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.price").value(83))
            .andExpect(jsonPath("$.sortOrder").value(88))
            .andExpect(jsonPath("$.ipCode").value("HANGZHOU-XIHU"));
        mvc.perform(get(PUBLIC + "/hangzhou-guihua")).andExpect(status().isOk())
            .andExpect(jsonPath("$.ipCode").value(org.hamcrest.Matchers.nullValue()));
        JsonNode admin = parse(mvc.perform(get(ADMIN + "/" + missing).header("Authorization", editor))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.cityCode").value("SUZHOU")).andExpect(jsonPath("$.enabled").value(false)));
        var enabled = (ObjectNode) admin.deepCopy();
        enabled.put("expectedVersion", enabled.remove("version").asLong());
        enabled.put("enabled", true);
        mvc.perform(put(ADMIN + "/" + missing).header("Authorization", editor).contentType("application/json")
                .content(mapper.writeValueAsString(enabled)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(get(PUBLIC + "/" + missing)).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(missing)).andExpect(jsonPath("$.cityCode").value("suzhou"));
        mvc.perform(delete(ADMIN + "/" + missing).header("Authorization", editor).param("expectedVersion", "1"))
            .andExpect(status().isNoContent());
        mvc.perform(get(PUBLIC + "/" + missing)).andExpect(status().isNotFound());
        mvc.perform(get(ADMIN + "/" + missing).header("Authorization", editor)).andExpect(status().isNotFound());
    }

    @Test void displayStatusAndRealBrandAssociationStayIndependentOfOrdinaryEdits() throws Exception {
        String editor = auth(973104, 2);
        String reader = auth(973105, 4);
        String linkedId = "compiled-link-test";
        String legacyId = "legacy-code-test";
        String oldCode = "HANGZHOU-LINK-OLD";
        String newCode = "HANGZHOU-LINK-NEW";
        String brandRoot = "/admin/v1/bird/brand-ips";
        ObjectNode bird = mapper.createObjectNode().put("name", "关联测试品牌").put("city", "杭州").put("code", oldCode);
        JsonNode original = parse(mvc.perform(post(brandRoot).header("Authorization", editor).contentType("application/json")
            .content(mapper.writeValueAsString(bird))).andExpect(status().isCreated()));
        String brandId = original.path("id").asText();
        String target = ADMIN + "/" + linkedId;
        String statusUrl = target + "/status";
        ObjectNode linked = (ObjectNode) mapper.readTree(write(linkedId, 0, true));
        linked.put("brandIpId", "1".repeat(32));
        mvc.perform(post(ADMIN).header("Authorization", editor).contentType("application/json").content(linked.toString()))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SHOP_BRAND_IP_NOT_FOUND"));
        linked.put("brandIpId", brandId);
        JsonNode created = parse(mvc.perform(post(ADMIN).header("Authorization", editor).contentType("application/json").content(linked.toString()))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.brandIpId").value(brandId))
            .andExpect(jsonPath("$.resolvedBrandIpId").value(brandId)).andExpect(jsonPath("$.ipCode").value("SHAOXING-GUIHUA"))
            .andExpect(jsonPath("$.brandIpCode").value(oldCode))
            .andExpect(jsonPath("$.cityCode").value("SHAOXING")));
        mvc.perform(get(PUBLIC + "/" + linkedId))
            .andExpect(status().isOk()).andExpect(jsonPath("$.brandIpId").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.brandIpCode").doesNotHaveJsonPath()).andExpect(jsonPath("$.ipCode").value("SHAOXING-GUIHUA"));
        ObjectNode legacy = (ObjectNode) mapper.readTree(write(legacyId, 0, true));
        legacy.put("ipCode", oldCode);
        mvc.perform(post(ADMIN).header("Authorization", editor).contentType("application/json").content(legacy.toString()))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.brandIpId").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.resolvedBrandIpId").value(brandId));
        mvc.perform(get(ADMIN).header("Authorization", reader).param("brandIpId", brandId).param("ipCode", "SHAOXING-GUIHUA"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(ADMIN).header("Authorization", reader).param("brandIpId", brandId).param("ipCode", oldCode))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(ADMIN).header("Authorization", reader).param("ipCode", "HANGZHOU-LINK"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));

        String disable = """
            {"enabled":false,"expectedVersion":1,"title":"这段额外字段不会覆盖商品"}
            """;
        mvc.perform(put(statusUrl).header("Authorization", reader).contentType("application/json").content(disable))
            .andExpect(status().isForbidden());
        JsonNode disabled = parse(mvc.perform(put(statusUrl).header("Authorization", editor).contentType("application/json").content(disable))
            .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.version").value(2)));
        var expectedDisabled = (ObjectNode) created.deepCopy();
        expectedDisabled.put("enabled", false).put("version", 2);
        assertThat(disabled).isEqualTo(expectedDisabled);
        mvc.perform(put(statusUrl).header("Authorization", editor).contentType("application/json").content(disable))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHOP_VERSION_CONFLICT"));
        mvc.perform(get(PUBLIC + "/" + linkedId)).andExpect(status().isNotFound());

        bird.put("name", "改名后的品牌").put("code", newCode);
        var brandEdit = mapper.createObjectNode().put("expectedVersion", original.path("draftVersion").asText());
        brandEdit.set("content", bird);
        JsonNode renamed = parse(mvc.perform(put(brandRoot + "/" + brandId).header("Authorization", editor)
            .contentType("application/json").content(brandEdit.toString())).andExpect(status().isOk()));
        mvc.perform(get(target).header("Authorization", reader))
            .andExpect(status().isOk()).andExpect(jsonPath("$.brandIpId").value(brandId))
            .andExpect(jsonPath("$.brandIpCode").value(newCode)).andExpect(jsonPath("$.ipCode").value("SHAOXING-GUIHUA"));
        mvc.perform(get(ADMIN + "/" + legacyId).header("Authorization", reader))
            .andExpect(status().isOk()).andExpect(jsonPath("$.resolvedBrandIpId").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get(ADMIN).header("Authorization", reader).param("brandIpId", brandId).param("ipCode", "SHAOXING-GUIHUA"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));

        var ordinaryOldClient = (ObjectNode) mapper.readTree(write(linkedId, 2, true));
        ordinaryOldClient.remove("enabled");
        mvc.perform(put(target).header("Authorization", editor).contentType("application/json").content(ordinaryOldClient.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3))
            .andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.brandIpId").value(brandId))
            .andExpect(jsonPath("$.brandIpCode").value(newCode)).andExpect(jsonPath("$.ipCode").value("SHAOXING-GUIHUA"));
        mvc.perform(delete(brandRoot + "/" + brandId).header("Authorization", editor)
            .param("expectedVersion", renamed.path("draftVersion").asText()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRAND_IP_LINKED_TO_SHOP_PRODUCTS"));
        mvc.perform(get(brandRoot + "/" + brandId).header("Authorization", reader)).andExpect(status().isOk());
        // Reproduce a legacy dangling link made before the deletion guard existed.
        var draft = (ObjectNode) mapper.readTree(db.queryForObject("SELECT draft FROM content_workspace WHERE id=1", String.class));
        var roles = (ArrayNode) draft.get("characters");
        for (int index = roles.size() - 1; index >= 0; index--) {
            if (brandId.equals(roles.get(index).path("id").asText())) roles.remove(index);
        }
        db.update("UPDATE content_workspace SET draft=? WHERE id=1", draft.toString());
        JsonNode replacement = parse(mvc.perform(post(brandRoot).header("Authorization", editor).contentType("application/json")
            .content(mapper.writeValueAsString(bird.put("name", "同码新品牌")))).andExpect(status().isCreated()));
        String replacementId = replacement.path("id").asText();
        assertThat(replacementId).isNotEqualTo(brandId);
        mvc.perform(get(target).header("Authorization", reader))
            .andExpect(status().isOk()).andExpect(jsonPath("$.brandIpId").value(brandId)).andExpect(jsonPath("$.ipCode").value("SHAOXING-GUIHUA"))
            .andExpect(jsonPath("$.brandIpCode").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.resolvedBrandIpId").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get(ADMIN).header("Authorization", reader).param("brandIpId", replacementId))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        ordinaryOldClient.put("expectedVersion", 3).putNull("brandIpId").put("ipCode", newCode);
        mvc.perform(put(target).header("Authorization", editor).contentType("application/json").content(ordinaryOldClient.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(4))
            .andExpect(jsonPath("$.brandIpId").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.resolvedBrandIpId").value(replacementId)).andExpect(jsonPath("$.ipCode").value(newCode));
        mvc.perform(get(ADMIN).header("Authorization", reader).param("brandIpId", replacementId))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(delete(brandRoot + "/" + replacementId).header("Authorization", editor)
            .param("expectedVersion", replacement.path("draftVersion").asText())).andExpect(status().isNoContent());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE oper_param=? AND title='SHOP_PRODUCT_STATUS'",Integer.class, linkedId))
            .isEqualTo(1);
    }
}
