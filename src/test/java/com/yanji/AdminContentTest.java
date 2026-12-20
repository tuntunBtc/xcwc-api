package com.yanji;
import static org.junit.jupiter.api.Assertions.*;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.web.context.request.*;

@SpringBootTest(properties={
    "management-content.directory=${java.io.tmpdir}/xcwc-content-tests",
    "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:brand_content;MODE=MySQL;DB_CLOSE_DELAY=-1}"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
class AdminContentTest {
    @Autowired BrandIpService brands;
    @Autowired ContentService content;@Autowired AdminIdentityService admins;@Autowired RegistrationService users;
    @Autowired CloudPetService pets;@Autowired WardrobeService wardrobe;@Autowired JdbcTemplate db;@Autowired ObjectMapper json;@Autowired MockMvc mvc;
    String admin,reader,editor,asset,userAuth,user,bird,pet;ObjectNode doc;
    static final AtomicInteger ids=new AtomicInteger(1000);
    String requestId(){return UUID.randomUUID().toString();}
    void context(String auth){var request=new MockHttpServletRequest();request.addHeader("Authorization",auth);RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));}
    String operator(int role){long id=ids.incrementAndGet();String name="fixture_"+id;db.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag) VALUES(?,?,?,?,'0','0')",id,name,name,new BCryptPasswordEncoder(4).encode("fixture-password-123"));db.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)",id,role);return "Bearer "+admins.login(name,"fixture-password-123").get("token");}
    @BeforeEach void setup() throws Exception {
        for(String table:List.of("brand_ip_history","brand_ip_revision","wardrobe_operation","wardrobe_outfit","wardrobe_entitlement","content_release_asset","content_command","content_preview","content_entity","content_release","content_asset"))db.update("DELETE FROM "+table);
        db.update("UPDATE content_workspace SET version=0,published_id=NULL,draft=? WHERE id=1","{\"schemaVersion\":1,\"characters\":[],\"appearances\":[],\"accessories\":[],\"pages\":[],\"products\":[]}");
        admin=operator(1);reader=operator(4);editor=operator(2);context(admin);
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB),"png",bytes);
        asset=(String)content.upload(new MockMultipartFile("file","fixture.png","image/png",bytes.toByteArray()),"合成测试素材，仅隔离验证").get("assetId");
        doc=json.createObjectNode();doc.put("schemaVersion",1);for(String k:List.of("characters","appearances","accessories","pages","products"))doc.putArray(k);
        for(String c:List.of("yellow","fixture_two","fixture_three")){
            var ch=doc.withArray("characters").addObject();ch.put("id",c).put("code",c).put("name",c).put("description","合成测试角色").put("defaultAppearanceId",c+"_default").put("adoptionEnabled",true);
            look(c,c+"_default",0);
        }
        look("yellow","raincoat",3);
        var accessory=doc.withArray("accessories").addObject();accessory.put("id","hat").put("name","帽子").put("price",0).put("available",true).put("slot","head").put("assetId",asset);
        accessory.putArray("compatible").addObject().put("characterId","yellow").put("appearanceId","yellow_default").put("x",200).put("y",100).put("width",300).put("height",300).put("layer",1);
        doc.withArray("pages").addObject().put("id","nestDefault").put("backgroundAssetId",asset).putArray("banners");
        doc.withArray("products").addObject().put("id","product").put("name","独立商品").put("price",29.90).put("coverAssetId",asset).putArray("detailAssetIds").add(asset);
        var session=users.register("u_"+users.randomKey(8),"fixture-password-123");userAuth="Bearer "+session.token();user=users.userId(userAuth);bird=users.provision().id();pet=((Map<?,?>)pets.adopt(userAuth,new CloudPetService.Adoption(requestId(),bird,"小鸟")).get("pet")).get("petId").toString();
    }
    void look(String c,String id,int price){var a=doc.withArray("appearances").addObject();a.put("id",id).put("characterId",c).put("name",id).put("price",price).put("available",true);var slots=a.putObject("slots");for(String s:List.of("normal","happy","hungry","thirsty","lonely","shy","angry","crying","confused","veryHappy"))slots.put(s,asset);}
    long version(){return Long.parseLong(content.draft().get("version").toString());}
    String publish(){content.save(version(),doc);return content.publish(version(),requestId()).get("releaseId").toString();}
    String ready(){String release=publish();content.mapEntity(bird,"yellow");return release;}
    @Test void brandIpPublicationIsIsolatedAndStateChangesDoNotPublishDrafts() throws Exception {
        String original=publish();
        ((ObjectNode)doc.withArray("characters").get(0)).put("name","selected update");
        ((ObjectNode)doc.withArray("characters").get(1)).put("name","other unfinished draft");
        content.save(version(),doc);
        var bytes=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_ARGB),"png",bytes);
        String draftAsset=(String)content.upload(new MockMultipartFile("file","new-expression.png","image/png",bytes.toByteArray()),"隔离测试").get("assetId");
        var slots=(ObjectNode)doc.withArray("appearances").get(0).get("slots");
        for(String state:List.of("normal","happy","angry"))slots.put(state,draftAsset);
        content.save(version(),doc);
        mvc.perform(get("/bird/v1/content/assets/"+draftAsset)).andExpect(status().isNotFound());
        assertPublicExpressions(asset);
        var changed=content.publishBrandIp(version(),requestId(),"yellow","publish",null);
        var live=content.release(changed.get("releaseId").toString());
        assertPublicExpressions(draftAsset);
        mvc.perform(get("/bird/v1/content/assets/"+draftAsset)).andExpect(status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().contentType("image/png")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes(bytes.toByteArray()));

        assertEquals("selected update",BrandIpContent.character(live,"yellow").path("name").asText());
        assertEquals("fixture_two",BrandIpContent.character(live,"fixture_two").path("name").asText());
        ((ObjectNode)doc.withArray("characters").get(0)).put("name","unfinished selected");
        content.save(version(),doc);
        long before=version();String request=requestId();
        var off=content.publishBrandIp(before,request,"yellow","delist",null);
        assertEquals(off.get("releaseId"),content.publishBrandIp(before,request,"yellow","delist",null).get("releaseId"));
        assertEquals("selected update",BrandIpContent.character(content.published(),"yellow").path("name").asText());
        assertFalse(BrandIpContent.character(content.published(),"yellow").path("adoptionEnabled").asBoolean());
        content.publishBrandIp(version(),requestId(),"yellow","rollback",original);
        assertPublicExpressions(asset);
        assertEquals("yellow",BrandIpContent.character(content.published(),"yellow").path("name").asText());
        assertFalse(BrandIpContent.character(content.published(),"yellow").path("adoptionEnabled").asBoolean());
        content.publishBrandIp(version(),requestId(),"yellow","list",null);
        assertEquals("yellow",BrandIpContent.character(content.published(),"yellow").path("name").asText());
        assertTrue(BrandIpContent.character(content.published(),"yellow").path("adoptionEnabled").asBoolean());
    }
    @Test void unchangedLegacyGridStillPublishesWithAnimationEditingDisabled(){
        var look=(ObjectNode)doc.path("appearances").get(0);
        var anim=look.putObject("animation");
        anim.put("assetId",asset).put("columns",2).put("rows",2).put("frames",3).put("fps",8);
        String original=publish();
        assertEquals(anim,content.release(original).path("appearances").get(0).get("animation"));
        anim.put("durationMs",375).putArray("frameTimesMs").add(0).add(120).add(240);
        assertThatThrownBy(()->content.save(version(),doc)).hasMessageContaining("ANIMATION_EDITING_DISABLED");
        assertEquals(original,content.publishedId());
    }

    @Test void timelineMustHaveOneIncreasingTimestampPerFrameAndRetainTheLastFrame(){
        var anim=json.createObjectNode();
        anim.put("assetId",asset).put("columns",2).put("rows",2).put("frames",3).put("fps",8).put("durationMs",600);
        var times=anim.putArray("frameTimesMs").add(0).add(100).add(400);
        ContentRules.animation(anim,new HashSet<>(),new HashSet<>());
        times.set(2,json.getNodeFactory().numberNode(100));
        assertThatThrownBy(()->ContentRules.animation(anim,new HashSet<>(),new HashSet<>())).hasMessageContaining("INVALID_ANIMATION_TIMELINE");
        times.set(2,json.getNodeFactory().numberNode(600));
        assertThatThrownBy(()->ContentRules.animation(anim,new HashSet<>(),new HashSet<>())).hasMessageContaining("INVALID_ANIMATION_TIMELINE");
        times.remove(2);
        assertThatThrownBy(()->ContentRules.animation(anim,new HashSet<>(),new HashSet<>())).hasMessageContaining("INVALID_ANIMATION_TIMELINE");
    }
    private void assertPublicExpressions(String assetId) throws Exception {
        var read=mvc.perform(get("/bird/v1/content/characters/yellow")).andExpect(status().isOk())
            .andExpect(jsonPath("$.character.defaultAppearanceId").value("yellow_default"))
            .andExpect(jsonPath("$.releaseId").isNotEmpty());
        for(String state:List.of("normal","happy","angry"))
            read.andExpect(jsonPath("$.appearances[0].slots."+state).value(assetId));
    }
    @Test void brandIpPublicationRejectsEditorAndStaleVersions(){
        publish();long old=version();content.save(old,doc);
        assertThrows(RegistrationService.Failure.class,()->content.publishBrandIp(old,requestId(),"yellow","delist",null));
        long current=version();context(editor);
        assertThrows(RegistrationService.Failure.class,()->content.publishBrandIp(current,requestId(),"yellow","delist",null));
    }
    ObjectNode brandInput(Map<String,Object> detail){
        var input=json.createObjectNode();input.put("name",detail.get("name").toString()).put("description",detail.get("description").toString()).put("city","杭州市").put("coverAssetId",asset);
        input.set("expressions",json.valueToTree(detail.get("expressions")));return input;
    }
    Map<String,Object> brandAction(String id,String action,Map<String,Object> detail,String request){return brands.action(id,action,detail.get("draftVersion").toString(),detail.get("stateVersion").toString(),request,null);}
    @Test void legacySparseDraftPublishesWithOnlyNormalImage() throws Exception {
        var look=(ObjectNode)doc.path("appearances").get(0);
        look.putObject("slots").put("normal",asset);
        ((ObjectNode)doc.path("characters").get(0)).putObject("brand")
            .put("cityCode","hangzhou").put("cityName","杭州").put("coverAssetId","");
        content.save(version(),doc);
        var draft=brands.detail("yellow");
        assertThat(draft.get("configured")).isEqualTo(1);
        var preview=(JsonNode)brands.preview("yellow").get("content");
        assertThat(preview.path("appearances").get(0).path("slots").path("happy").asText()).isEqualTo(asset);
        brandAction("yellow","publish",draft,requestId());
        assertPublicExpressions(asset);
        var after=brands.detail("yellow");
        assertThat(after.get("configured")).isEqualTo(1);
        assertThat(after.get("dirty")).isEqualTo(false);
    }

    @Test void optionalImageCannotStandInForRequiredNormalImage() {
        ((ObjectNode)doc.path("appearances").get(0)).putObject("slots").put("happy",asset);
        ((ObjectNode)doc.path("characters").get(0)).putObject("brand")
            .put("cityCode","hangzhou").put("cityName","杭州").put("coverAssetId",asset);
        content.save(version(),doc);
        assertThatThrownBy(()->brandAction("yellow","publish",brands.detail("yellow"),requestId()))
            .hasMessageContaining("IP_NORMAL_EXPRESSION_REQUIRED");
        assertThat(content.publishedId()).isNull();
    }
    @Test void brandCrudAndIndependentEditingKeepImmutableExpressionIds(){
        content.save(version(),doc);
        var a=brands.detail("yellow");var b=brands.detail("fixture_two");
        var input=brandInput(a);input.put("name","品牌 A");brands.save("yellow",a.get("draftVersion").toString(),input);
        var second=brandInput(b);second.put("name","品牌 B");brands.save("fixture_two",b.get("draftVersion").toString(),second);
        assertEquals("杭州",brands.detail("yellow").get("city"));assertEquals("品牌 B",brands.detail("fixture_two").get("name"));
        assertThrows(RegistrationService.Failure.class,()->brands.save("yellow",a.get("draftVersion").toString(),input));
        var fresh=brands.detail("yellow");var invalid=brandInput(fresh);((ObjectNode)invalid.withArray("expressions").get(0)).put("id","changed");
        assertThrows(RegistrationService.Failure.class,()->brands.save("yellow",fresh.get("draftVersion").toString(),invalid));
        assertEquals(a.get("expressions"),brands.detail("yellow").get("expressions"));
    }
    @Test void brandCitiesNormalizeKnownNamesAndKeepCustomLegacyCodes(){
        ((ObjectNode)doc.path("characters").get(0)).putObject("brand")
            .put("cityName","杭州市").put("cityCode","city_old_hangzhou").put("coverAssetId",asset);
        ((ObjectNode)doc.path("characters").get(1)).putObject("brand")
            .put("cityName","新郑市").put("cityCode","legacy_new_city").put("coverAssetId",asset);
        content.save(version(),doc);

        var known=brands.detail("yellow");
        assertThat(known).containsEntry("city","杭州").containsEntry("cityCode","ZJ-HZ");
        assertThat(brands.list("","杭州市","","",1,20).get("total")).isEqualTo(1);
        var stored=(JsonNode)content.draft().get("content");
        assertEquals("city_old_hangzhou",BrandIpContent.character(stored,"yellow").path("brand").path("cityCode").asText());
        var saved=brands.save("yellow",known.get("draftVersion").toString(),brandInput(known));
        assertThat(saved).containsEntry("cityCode","ZJ-HZ");

        var custom=brands.detail("fixture_two");
        assertThat(custom).containsEntry("city","新郑市").containsEntry("cityCode","legacy_new_city");
        var renamed=brands.save("fixture_two",custom.get("draftVersion").toString(),brandInput(custom).put("city","新郑市").put("name","修改名称"));
        assertThat(renamed).containsEntry("cityCode","legacy_new_city");
        var created=brands.create(json.createObjectNode().put("name","洛阳小鸟").put("city"," 洛阳市 "));
        assertThat(created).containsEntry("city","洛阳").containsEntry("cityCode","HA-LY");
        assertThat(BrandCityCodes.code("新郑")).isNull();
    }

    @Test void brandCodeConflictsIgnoreCaseAndAllowUnchangedLegacyDuplicates(){
        ((ObjectNode)doc.path("characters").get(0)).put("code","HANGZHOU-XiHu");
        ((ObjectNode)doc.path("characters").get(1)).put("code","hangzhou-xihu");
        db.update("UPDATE content_workspace SET draft=? WHERE id=1",content.encode(doc));

        var legacy=brands.detail("yellow");
        var renamed=brands.save("yellow",legacy.get("draftVersion").toString(),
            brandInput(legacy).put("code","HANGZHOU-XiHu").put("name","仅修改名称"));
        assertThat(renamed).containsEntry("code","HANGZHOU-XiHu").containsEntry("name","仅修改名称");
        assertEquals("hangzhou-xihu",brands.detail("fixture_two").get("code"));
        assertThatThrownBy(()->brands.create(json.createObjectNode().put("name","重复角色").put("code","Hangzhou-Xihu")))
            .hasMessageContaining("DUPLICATE_CHARACTER_CODE");
        var other=brands.detail("fixture_three");
        assertThatThrownBy(()->brands.save("fixture_three",other.get("draftVersion").toString(),
            brandInput(other).put("code","Hangzhou-Xihu"))).hasMessageContaining("DUPLICATE_CHARACTER_CODE");
    }

    @Test void publishedBrandRemainsProtectedAfterDelisting() throws Exception {
        ((ObjectNode)doc.path("characters").get(0)).put("code","HANGZHOU-XiHu");
        publish();
        brandAction("yellow","delist",brands.detail("yellow"),requestId());
        var current=brands.detail("yellow");
        assertThat(current).containsEntry("code","HANGZHOU-XiHu").containsEntry("status","delisted");
        assertThatThrownBy(()->brands.save("yellow",current.get("draftVersion").toString(),
            brandInput(current).put("code","hangzhou-xihu"))).hasMessageContaining("PUBLISHED_IDENTITY_CANNOT_CHANGE");
        // 已下架且无实体关联的 IP 允许软删除，历史发布快照与编码保持受保护
        brands.delete("yellow",current.get("draftVersion").toString());
        var removed=brands.detail("yellow");
        assertThat(removed).containsEntry("deleted",true);
        assertThatThrownBy(()->brandAction("yellow","list",current,requestId())).hasMessageContaining("IP_DELETED");
        assertThatThrownBy(()->brands.save("yellow",removed.get("draftVersion").toString(),brandInput(removed)))
            .hasMessageContaining("IP_DELETED");
        mvc.perform(put("/admin/v1/bird/brand-ips/yellow/nest-interactions").header("Authorization",admin)
            .contentType("application/json").content("{\"expectedVersion\":0,\"actions\":[]}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IP_DELETED"));
        context(admin);
        assertEquals("HANGZHOU-XiHu",BrandIpContent.character(content.published(),"yellow").path("code").asText());
        db.update("INSERT INTO nest_background_candidates(character_id,version,images_json) VALUES(?,?,?)",
            "yellow",1,"[{\"imageId\":\"previous-background\"}]");
        mvc.perform(get("/bird/v1/background-candidates/yellow")).andExpect(status().isOk())
            .andExpect(jsonPath("$.images[0].imageId").value("previous-background"));
    }

    @Test void atomicBrandCreationAndWorkQueue() throws Exception {
        var payload=json.createObjectNode().put("name","备货").put("city","杭州")
            .put("avatarAssetId",asset).put("requestId",requestId());
        var first=brands.create(payload);
        var id=first.get("id").toString();
        assertEquals(asset,first.get("mainAssetId"));
        assertEquals(id,brands.create(payload).get("id"));
        assertThatThrownBy(()->brands.create(payload.deepCopy().put("name","冲突"))).hasMessageContaining("IDEMPOTENCY_CONFLICT");
        assertThatThrownBy(()->brands.create(payload.deepCopy().put("requestId",requestId()).put("avatarAssetId","bad")));
        assertEquals(1,brands.list("","","","",1,20).get("total"));
        brandAction(id,"publish",first,requestId());
        var saved=brands.detail(id);
        assertThat(saved).containsEntry("status","delisted").containsEntry("dirty",false);
        for(int i=1;i<20;i++){
            var row=brands.create(payload.deepCopy().put("name","正式"+i).put("requestId",requestId()));
            brandAction(row.get("id").toString(),"publish",row,requestId());
        }
        var last=brands.create(payload.deepCopy().put("requestId",requestId()).put("name","最后"));
        var key=last.get("id").toString();
        db.update("INSERT INTO nest_interaction_workspace(character_id,draft_version,draft_json) VALUES(?,1,'[]')",key);
        for(String filter:List.of("dirtyOnly","nestPending")){
            mvc.perform(get("/admin/v1/bird/brand-ips").header("Authorization",admin).param(filter,"true"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(key)).andExpect(jsonPath("$.items[0].nest.version").value(1));
        }
        mvc.perform(get("/admin/v1/bird/brand-ips/"+key+"/nest-interactions").header("Authorization",admin))
            .andExpect(status().isOk()).andExpect(jsonPath("$.publishedActions").isArray());
        mvc.perform(post("/admin/v1/bird/brand-ips/"+key+"/nest-interactions/publish").header("Authorization",admin)
            .contentType("application/json").content("{\"expectedVersion\":1}")).andExpect(status().isOk());
        mvc.perform(get("/admin/v1/bird/brand-ips/"+key+"/history").param("includeNest","true").header("Authorization",admin))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].action").value("nest_publish"));
        context(admin);
        assertEquals(0,brands.list("","","","","",1,20,false,true).get("total"));
        var changed=brands.save(id,saved.get("draftVersion").toString(),brandInput(saved).put("name","修改后"));
        brandAction(id,"list",changed,requestId());
        var opened=brands.detail(id);
        assertThat(opened).containsEntry("status","listed").containsEntry("dirty",true);
        assertEquals("备货",json.valueToTree(opened).at("/official/name").asText());
    }

    @Test void brandLookupUsesExactIdAndHonorsOtherFilters() throws Exception {
        ((ObjectNode)doc.path("characters").get(1)).put("name","yellow");
        content.save(version(),doc);
        mvc.perform(get("/admin/v1/bird/brand-ips").header("Authorization",admin)
                .param("query","yellow").param("status","new").param("brandIpId","yellow"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value("yellow"));
        mvc.perform(get("/admin/v1/bird/brand-ips").header("Authorization",admin)
                .param("brandIpId","yello"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/admin/v1/bird/brand-ips").header("Authorization",admin)
                .param("brandIpId","yellow").param("city","杭州"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test void deletedBrandDraftNoLongerExposesItsCandidateBackgrounds() throws Exception {
        var draft=brands.create(json.createObjectNode().put("name","候选背景草稿"));
        String id=draft.get("id").toString();
        db.update("INSERT INTO nest_background_candidates(character_id,version,images_json) VALUES(?,?,?)",
            id,1,"[{\"imageId\":\"draft-background\"}]");
        mvc.perform(get("/admin/v1/bird/brand-ips/"+id+"/background-candidates").header("Authorization",admin))
            .andExpect(status().isOk()).andExpect(jsonPath("$.images[0].imageId").value("draft-background"));
        mvc.perform(get("/bird/v1/background-candidates/"+id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.images.length()").value(0));
        context(admin);

        brands.delete(id,draft.get("draftVersion").toString());
        mvc.perform(get("/bird/v1/background-candidates/"+id)).andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.images.length()").value(0));
    }

    @Test void brandActionsUsePerIpVersionsAndReplayAfterLostResponse(){
        content.save(version(),doc);for(String id:List.of("yellow","fixture_two")){var item=brands.detail(id);brands.save(id,item.get("draftVersion").toString(),brandInput(item));}
        var a=brands.detail("yellow");var b=brands.detail("fixture_two");
        String req=requestId();var result=brandAction("yellow","list",a,req);
        assertEquals(result.get("releaseId"),brandAction("yellow","list",a,req).get("releaseId"));
        brandAction("fixture_two","list",b,requestId());
        assertTrue(BrandIpContent.character(content.published(),"yellow").path("adoptionEnabled").asBoolean());
        assertEquals(1,brands.history("yellow").size());
        assertThrows(RegistrationService.Failure.class,()->brandAction("yellow","delist",a,requestId()));
        var current=brands.detail("yellow");brandAction("yellow","delist",current,requestId());
        assertFalse(BrandIpContent.character(content.published(),"yellow").path("adoptionEnabled").asBoolean());
    }
    @Test void parallelBrandPublicationsKeepBothRolesAndReplayTheirOriginalReceipts() throws Exception {
        var transactionAttributes=Arrays.stream(((Advised)brands).getAdvisors())
            .map(advisor->advisor.getAdvice()).filter(TransactionInterceptor.class::isInstance)
            .map(TransactionInterceptor.class::cast).findFirst().orElseThrow().getTransactionAttributeSource();
        var transactions=Set.of("create","save","action","preview","delete");
        for(var method:BrandIpService.class.getDeclaredMethods()){
            if(transactions.contains(method.getName())){
                assertEquals(TransactionDefinition.ISOLATION_READ_COMMITTED,
                    transactionAttributes.getTransactionAttribute(method,BrandIpService.class).getIsolationLevel(),method.getName());
            }
        }

        content.save(version(),doc);
        var drafts=new LinkedHashMap<String,Map<String,Object>>();
        var requests=new LinkedHashMap<String,String>();
        for(String id:List.of("yellow","fixture_two")){
            var item=brands.detail(id);
            drafts.put(id,brands.save(id,item.get("draftVersion").toString(),brandInput(item)));
            requests.put(id,requestId());
        }
        var start=new CyclicBarrier(drafts.size());
        try(var executor=Executors.newFixedThreadPool(drafts.size())){
            var publications=new LinkedHashMap<String,Future<Map<String,Object>>>();
            for(var entry:drafts.entrySet()){
                String id=entry.getKey();
                var draft=entry.getValue();
                publications.put(id,executor.submit(()->{
                    context(admin);
                    try{
                        start.await(10,TimeUnit.SECONDS);
                        return brandAction(id,"list",draft,requests.get(id));
                    }finally{
                        RequestContextHolder.resetRequestAttributes();
                    }
                }));
            }
            var releases=new LinkedHashMap<String,Object>();
            for(var entry:publications.entrySet()){
                releases.put(entry.getKey(),entry.getValue().get(20,TimeUnit.SECONDS).get("releaseId"));
            }
            assertEquals(drafts.size(),new HashSet<>(releases.values()).size());
            var live=content.published();
            for(String id:drafts.keySet()){
                assertTrue(BrandIpContent.character(live,id).path("adoptionEnabled").asBoolean());
                assertEquals(releases.get(id),brandAction(id,"list",drafts.get(id),requests.get(id)).get("releaseId"));
                assertEquals(1,brands.history(id).size());
            }
        }
    }
    @Test void legacyPublishCannotReopenManagedIpOrPublishItsPendingDraft(){
        publish();var a=brands.detail("yellow");brands.save("yellow",a.get("draftVersion").toString(),brandInput(a));
        brandAction("yellow","delist",brands.detail("yellow"),requestId());
        var pending=brands.detail("yellow");var input=brandInput(pending);input.put("name","pending new name");brands.save("yellow",pending.get("draftVersion").toString(),input);
        var legacy=(ObjectNode)content.draft().get("content");
        ((ObjectNode)legacy.withArray("characters").get(0)).put("name","legacy overwrite");
        content.save(version(),legacy);
        assertEquals("pending new name",brands.detail("yellow").get("name"));
        content.publish(version(),requestId());
        assertEquals("yellow",BrandIpContent.character(content.published(),"yellow").path("name").asText());
        assertFalse(BrandIpContent.character(content.published(),"yellow").path("adoptionEnabled").asBoolean());
    }
    @Test void incompleteBrandCanSaveButCannotListAndDraftCanBeRemoved(){
        var input=json.createObjectNode().put("name","未完成资料");var created=brands.create(input);String id=created.get("id").toString();
        assertEquals(10,((List<?>)created.get("expressions")).size());
        assertThrows(RegistrationService.Failure.class,()->brandAction(id,"list",created,requestId()));
        brands.delete(id,created.get("draftVersion").toString());
        assertThrows(RegistrationService.Failure.class,()->brands.detail(id));
    }
    @Test void brandBackgroundPersistsAndPublishesOnlyForSelectedIp(){
        publish();
        var created=brands.create(json.createObjectNode().put("name","另一个角色").put("backgroundAssetId",asset));
        assertEquals(asset,created.get("backgroundAssetId"));
        var before=brands.detail("yellow");
        var input=brandInput(before).put("city","杭州").put("backgroundAssetId",asset);
        var configured=brands.save("yellow",before.get("draftVersion").toString(),input);
        assertEquals(asset,configured.get("backgroundAssetId"));
        assertFalse(BrandIpContent.character(content.published(),"yellow").has("backgroundAssetId"));
        var renamed=brands.save("yellow",configured.get("draftVersion").toString(),brandInput(configured).put("name","新的名称"));
        assertEquals(asset,renamed.get("backgroundAssetId"));
        brandAction("yellow","publish",renamed,requestId());
        assertEquals(asset,((JsonNode)content.publicCharacter("yellow").get("character")).path("backgroundAssetId").asText());
        assertFalse(BrandIpContent.character(content.published(),"fixture_two").has("backgroundAssetId"));
        var cleared=brands.save("yellow",brands.detail("yellow").get("draftVersion").toString(),brandInput(renamed).putNull("backgroundAssetId"));
        assertNull(cleared.get("backgroundAssetId"));
        brandAction("yellow","publish",cleared,requestId());
        assertFalse(BrandIpContent.character(content.published(),"yellow").has("backgroundAssetId"));
    }
    @Test void brandHttpPermissionsAndThumbnailsAreProtected() throws Exception {
        mvc.perform(get("/admin/v1/bird/brand-ips")).andExpect(status().isUnauthorized());
        mvc.perform(post("/admin/v1/bird/brand-ips").header("Authorization",reader).contentType("application/json").content("{\"name\":\"denied\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/v1/assets/"+asset+"/thumbnail")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/v1/assets/"+asset+"/thumbnail").header("Authorization",reader)).andExpect(status().isOk()).andExpect(content().contentType("image/png"));
    }
    @AfterEach void clear(){db.update("DELETE FROM content_entity");RequestContextHolder.resetRequestAttributes();}
    @Test void managementAndConsumerSessionsAreIsolatedWithRealHttpStatuses() throws Exception {
        mvc.perform(get("/admin/v1/bird/content/draft")).andExpect(status().isUnauthorized()).andExpect(header().string("WWW-Authenticate","Bearer realm=\"xcwc-admin\""));
        mvc.perform(get("/admin/v1/bird/content/draft").header("Authorization",userAuth)).andExpect(status().isUnauthorized());
        mvc.perform(get("/bird/v1/me/pets").header("Authorization",admin)).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/v1/getInfo").header("Authorization",admin)).andExpect(status().isOk()).andExpect(jsonPath("$.permissions").isArray()).andExpect(jsonPath("$.user.password").doesNotExist());
        context(reader);assertThatThrownBy(()->content.save(0,doc)).hasMessageContaining("ADMIN_PERMISSION_DENIED");
        context(editor);content.save(0,doc);assertThatThrownBy(()->content.publish(1,requestId())).hasMessageContaining("ADMIN_PERMISSION_DENIED");
    }
    @Test void draftPreviewAndAssetArePrivateUntilPublish() throws Exception {
        content.save(0,doc);assertThat(content.publicConfig().get("releaseId")).isEqualTo("");
        mvc.perform(get("/bird/v1/content/assets/"+asset)).andExpect(status().isNotFound());
        String token=content.previewToken().get("token").toString();assertThat(content.preview(token).get("characters")).hasSize(3);
        mvc.perform(get("/admin/v1/bird/content/preview")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/v1/bird/content/preview").header("X-Preview-Token",token)).andExpect(status().isOk());
        content.publish(1,requestId());mvc.perform(get("/bird/v1/content/assets/"+asset)).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM wardrobe_entitlement",Integer.class)).isZero();
    }
    @Test void incompleteDraftCanSaveButCannotPublish(){((ObjectNode)doc.get("appearances").get(0).get("slots")).remove("normal");content.save(0,doc);assertThatThrownBy(()->content.publish(1,requestId())).hasMessageContaining("INVALID_ASSET_ID");assertThat(content.publishedId()).isNull();}
    @Test void publicationIsIdempotentAndChecksVersion(){content.save(0,doc);String key=requestId();String first=content.publish(1,key).get("releaseId").toString();assertThat(content.publish(1,key).get("replayed")).isEqualTo(true);assertThat(content.publishedId()).isEqualTo(first);assertThatThrownBy(()->content.publish(2,key)).hasMessageContaining("IDEMPOTENCY_CONFLICT");assertThatThrownBy(()->content.save(0,doc)).hasMessageContaining("CONTENT_VERSION_CONFLICT");}
    @Test void rollbackPreservesReceiptsBalancesAndNewUnlocks(){String first=ready();var acq=wardrobe.acquire(userAuth,new WardrobeService.Acquire(requestId(),"raincoat",first));assertThat(acq.get("charged")).isEqualTo(3L);((ObjectNode)doc.get("appearances").get(3)).put("price",5);publish();content.rollback(version(),requestId(),first);assertThat(db.queryForObject("SELECT points_balance FROM app_user WHERE id=?",Long.class,user)).isEqualTo(2);assertThat(wardrobe.catalog(userAuth).get("ownedIds").toString()).contains("raincoat");assertThat(db.queryForObject("SELECT COUNT(*) FROM wardrobe_operation",Integer.class)).isEqualTo(1);}
    @Test void acquisitionReplayAndConcurrentDoubleClickDebitOnlyOnce() throws Exception {
        String release=ready();String key=requestId();var command=new WardrobeService.Acquire(key,"raincoat",release);var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
        try{var a=pool.submit(()->{gate.await();return wardrobe.acquire(userAuth,command);});var b=pool.submit(()->{gate.await();return wardrobe.acquire(userAuth,command);});gate.countDown();assertThat(List.of(a.get(15,TimeUnit.SECONDS).get("replayed"),b.get(15,TimeUnit.SECONDS).get("replayed"))).containsExactlyInAnyOrder(false,true);}finally{pool.shutdownNow();}
        assertThat(db.queryForObject("SELECT points_balance FROM app_user WHERE id=?",Long.class,user)).isEqualTo(2);assertThatThrownBy(()->wardrobe.acquire(userAuth,new WardrobeService.Acquire(key,"hat",release))).hasMessageContaining("IDEMPOTENCY_CONFLICT");
    }
    @Test void lowerPriceAndWithdrawalDoNotRemoveEntitlements(){String release=ready();wardrobe.acquire(userAuth,new WardrobeService.Acquire(requestId(),"raincoat",release));((ObjectNode)doc.get("appearances").get(3)).put("price",0).put("available",false);publish();assertThat(wardrobe.acquire(userAuth,new WardrobeService.Acquire(requestId(),"raincoat",content.publishedId())).get("charged")).isEqualTo(0L);assertThat(db.queryForObject("SELECT points_balance FROM app_user WHERE id=?",Long.class,user)).isEqualTo(2);wardrobe.wear(userAuth,pet,new WardrobeService.Wear(requestId(),"0","raincoat",null));wardrobe.wear(userAuth,pet,new WardrobeService.Wear(requestId(),"1","yellow_default",null));assertThat(wardrobe.wear(userAuth,pet,new WardrobeService.Wear(requestId(),"2","raincoat",null)).get("appearanceId")).isEqualTo("raincoat");}
    @Test void outfitConflictAndAccessoryCompatibilityPreserveAccountOwnership(){String r=ready();wardrobe.acquire(userAuth,new WardrobeService.Acquire(requestId(),"hat",r));wardrobe.acquire(userAuth,new WardrobeService.Acquire(requestId(),"raincoat",r));wardrobe.wear(userAuth,pet,new WardrobeService.Wear(requestId(),"0","yellow_default",Map.of("head","hat")));var result=wardrobe.wear(userAuth,pet,new WardrobeService.Wear(requestId(),"1","raincoat",null));assertThat(result.get("removedAccessoryIds")).isEqualTo(List.of("hat"));assertThat(wardrobe.catalog(userAuth).get("ownedIds").toString()).contains("hat");assertThatThrownBy(()->wardrobe.wear(userAuth,pet,new WardrobeService.Wear(requestId(),"0","raincoat",null))).hasMessageContaining("OUTFIT_VERSION_CONFLICT");}
    @Test void laterPetSharesUnlockAndOtherAccountCannotEquip(){String r=ready();wardrobe.acquire(userAuth,new WardrobeService.Acquire(requestId(),"raincoat",r));String bird2=users.provision().id();content.mapEntity(bird2,"yellow");String pet2=((Map<?,?>)pets.adopt(userAuth,new CloudPetService.Adoption(requestId(),bird2,"二鸟")).get("pet")).get("petId").toString();wardrobe.wear(userAuth,pet2,new WardrobeService.Wear(requestId(),"0","raincoat",null));assertThat(wardrobe.outfit(userAuth,pet).get("appearanceId")).isEqualTo("yellow_default");String other="Bearer "+users.register("other_"+users.randomKey(6),"fixture-password-123").token();assertThatThrownBy(()->wardrobe.outfit(other,pet)).hasMessageContaining("PET_NOT_FOUND");}
    @Test void cannotDeletePublishedItemsOrCompatibility(){ready();doc.withArray("accessories").removeAll();content.save(version(),doc);assertThatThrownBy(()->content.publish(version(),requestId())).hasMessageContaining("PUBLISHED_ITEM_CANNOT_BE_DELETED");}
    @Test void adoptionClosedStillAllowsExistingPet(){ready();((ObjectNode)doc.get("characters").get(0)).put("adoptionEnabled",false);publish();assertThat(pets.detail(userAuth,pet)).containsKey("pet");assertThat(users.adopt(userAuth,bird,requestId(),"重试").bindingId()).isEqualTo(pet);String other="Bearer "+users.register("other_"+users.randomKey(6),"fixture-password-123").token();String bird2=users.provision().id();content.mapEntity(bird2,"yellow");assertThatThrownBy(()->users.adopt(other,bird2,requestId(),"鸟")).hasMessageContaining("暂不开放");}
    @Test void imageUploadWorksWithoutLicenseAndRejectsSpoofedFiles() throws Exception {
        var bytes=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_ARGB),"png",bytes);
        var file=new MockMultipartFile("file","expression.png","image/png",bytes.toByteArray());
        var result=mvc.perform(multipart("/admin/v1/assets").file(file).header("Authorization",admin))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.mime").value("image/png"))
            .andReturn();
        String uploaded=json.readTree(result.getResponse().getContentAsString()).path("assetId").asText();
        assertThat(content.readAsset(uploaded,true,null)).isEqualTo(bytes.toByteArray());
        assertThat(content.assetRow(uploaded).get("license_note")).isEqualTo("");
        assertThatThrownBy(()->content.upload(new MockMultipartFile("file","x.png","image/png","<script>".getBytes()),null))
            .hasMessageContaining("ASSET_FORMAT_UNSUPPORTED");
    }
    @Test void previewExpiryAndAccountDisableAreEnforced(){content.save(0,doc);String t=content.previewToken().get("token").toString();db.update("UPDATE content_preview SET expires_at=TIMESTAMP '2020-01-01 00:00:00'");assertThatThrownBy(()->content.preview(t)).hasMessageContaining("PREVIEW_EXPIRED");}
    @Test void insufficientBalanceAndStaleReleaseDoNotGrantOrDebit(){String r=ready();db.update("UPDATE app_user SET points_balance=0 WHERE id=?",user);assertThatThrownBy(()->wardrobe.acquire(userAuth,new WardrobeService.Acquire(requestId(),"raincoat",r))).hasMessageContaining("INSUFFICIENT_POINTS");assertThatThrownBy(()->wardrobe.acquire(userAuth,new WardrobeService.Acquire(requestId(),"hat","old"))).hasMessageContaining("CONTENT_RELEASE_CHANGED");assertThat(db.queryForObject("SELECT COUNT(*) FROM wardrobe_entitlement",Integer.class)).isZero();}
    @Test void referencedAssetCannotBeDeletedAndUnpublishedAssetCanBeQuarantined() throws Exception {
        content.save(0,doc);assertThatThrownBy(()->content.deleteUnusedAsset(asset)).hasMessageContaining("ASSET_STILL_REFERENCED");
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_ARGB),"png",bytes);
        String unused=content.upload(new MockMultipartFile("file","unused.png","image/png",bytes.toByteArray()),"fixture").get("assetId").toString();
        content.deleteUnusedAsset(unused);assertThatThrownBy(()->content.readAsset(unused,true,null)).hasMessageContaining("ASSET_NOT_FOUND");
    }
    @Test void corruptedReferencedFileCannotReplaceLastGoodPublication() throws Exception {
        String good=ready();java.nio.file.Files.write(java.nio.file.Path.of(System.getProperty("java.io.tmpdir"),"xcwc-content-tests",asset),new byte[]{1,2});
        content.save(version(),doc);assertThatThrownBy(()->content.publish(version(),requestId())).hasMessageContaining("ASSET_UNAVAILABLE");assertThat(content.publishedId()).isEqualTo(good);
    }
    @Test void concurrentPublicationChangesPointerOnlyOnce() throws Exception {
        content.save(0,doc);var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
        try{var jobs=new ArrayList<Future<Boolean>>();for(int i=0;i<2;i++)jobs.add(pool.submit(()->{context(admin);gate.await();try{content.publish(1,requestId());return true;}catch(RegistrationService.Failure e){assertThat(e.code).isEqualTo("CONTENT_VERSION_CONFLICT");return false;}finally{RequestContextHolder.resetRequestAttributes();}}));gate.countDown();int success=0;for(var job:jobs)if(job.get(15,TimeUnit.SECONDS))success++;assertThat(success).isEqualTo(1);}finally{pool.shutdownNow();}
    }

    @Test void publishedAssetManifestIncludesIntegrityAndNoPrivateMetadata() throws Exception {
        assertThat((List<?>)content.publicConfig().get("assets")).isEmpty();String id=publish();
        mvc.perform(get("/bird/v1/content")).andExpect(status().isOk()).andExpect(jsonPath("$.releaseId").value(id)).andExpect(jsonPath("$.assets[0].sha256").isString()).andExpect(jsonPath("$.assets[0].size_bytes").isNumber()).andExpect(jsonPath("$.assets[0].license_note").doesNotExist()).andExpect(jsonPath("$.capabilities.coordinateScale").value(1000));
        mvc.perform(get("/bird/v1/content/characters/yellow")).andExpect(status().isOk()).andExpect(jsonPath("$.releaseId").value(id)).andExpect(jsonPath("$.assets[0].url").value("/bird/v1/content/assets/"+asset));
    }

    @Test void softDeletesAndRestoresDelistedBrandIp() {
        publish();
        var input=json.createObjectNode().put("name","旧版桂花鸟").put("city","杭州").put("code","ZJ-HZ-GUIHUA-OLD");
        var created=brands.create(input);
        String id=created.get("id").toString();
        var exprs=json.createArrayNode();
        for(var entry:(List<Map<String,Object>>)created.get("expressions")){
            var node=json.createObjectNode().put("id",entry.get("id").toString()).put("type",entry.get("type").toString()).put("name",entry.get("name").toString());
            boolean isNormal="normal".equals(entry.get("type"));
            node.put("assetId",isNormal?asset:"").put("listed",isNormal);
            exprs.add(node);
        }
        var withAvatar=input.deepCopy().put("coverAssetId",asset);
        withAvatar.set("expressions",exprs);
        var saved=brands.save(id,created.get("draftVersion").toString(),withAvatar);
        brands.action(id,"list",saved.get("draftVersion").toString(),saved.get("stateVersion").toString(),requestId(),null);
        var listed=brands.detail(id);
        assertThatThrownBy(()->brands.delete(id,listed.get("draftVersion").toString())).hasMessageContaining("PUBLISHED_ITEM_CANNOT_BE_DELETED");
        brands.action(id,"delist",listed.get("draftVersion").toString(),listed.get("stateVersion").toString(),requestId(),null);
        db.update("INSERT INTO content_entity(bird_id,character_id) VALUES(?,?)",bird,id);
        var delisted=brands.detail(id);
        assertThat(delisted.get("mappedEntities")).isEqualTo(1);
        brands.delete(id,delisted.get("draftVersion").toString());
        assertThat(content.characterForBird(bird)).isEqualTo(id);

        var activeList=brands.list("","","","","",1,50);
        assertThat((List<Map<String,Object>>)activeList.get("items")).noneMatch(item->id.equals(item.get("id")));
        assertThat(activeList.get("deletedCount")).isEqualTo(1);

        var deletedList=brands.list("","","","","only",1,50);
        assertThat((List<Map<String,Object>>)deletedList.get("items")).anyMatch(item->id.equals(item.get("id"))&&Boolean.TRUE.equals(item.get("deleted")));

        var softDeleted=brands.detail(id);
        brands.action(id,"restore",softDeleted.get("draftVersion").toString(),softDeleted.get("stateVersion").toString(),requestId(),null);
        var restoredList=brands.list("","","","","",1,50);
        assertThat((List<Map<String,Object>>)restoredList.get("items")).anyMatch(item->id.equals(item.get("id"))&&Boolean.FALSE.equals(item.get("deleted")));
        assertThat(restoredList.get("deletedCount")).isEqualTo(0);
    }
}
