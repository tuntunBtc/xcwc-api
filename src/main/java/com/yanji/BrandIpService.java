package com.yanji;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BrandIpService {
    private final JdbcTemplate db;
    private final ContentService content;
    private final AdminAccess access;
    private final RegistrationService keys;
    private final ShopCatalogService shop;
    static final List<String> NAMES=List.of("正常","开心","饥饿","口渴","需要陪伴","害羞","生气","大哭","疑惑","很开心");
    public BrandIpService(JdbcTemplate db,ContentService content,AdminAccess access,RegistrationService keys,ShopCatalogService shop){this.db=db;this.content=content;this.access=access;this.keys=keys;this.shop=shop;}
    private ObjectNode draft(){return (ObjectNode)content.parse(db.queryForObject("SELECT draft FROM content_workspace WHERE id=1",String.class));}
    private Map<String,Object> lock(){return db.queryForMap("SELECT * FROM content_workspace WHERE id=1 FOR UPDATE");}
    private ObjectNode lockedDraft(Map<String,Object> workspace){
        return (ObjectNode)content.parse((String)workspace.get("draft"));
    }
    private JsonNode role(JsonNode doc,String id){var r=BrandIpContent.character(doc,id);if(r==null)throw ContentService.failure(HttpStatus.NOT_FOUND,"CHARACTER_NOT_FOUND");return r;}
    private JsonNode look(JsonNode doc,JsonNode role){return ContentRules.index(doc,"appearances",5000).get(role.path("defaultAppearanceId").asText());}
    private String expressionId(String look,String type){return UUID.nameUUIDFromBytes(("expression:"+look+":"+type).getBytes(StandardCharsets.UTF_8)).toString().replace("-","");}
    private ObjectNode normalized(JsonNode doc,String id){
        var r=role(doc,id);var l=look(doc,r);ObjectNode item=r.deepCopy();item.remove("adoptionEnabled");
        ObjectNode result=content.parse("{}").deepCopy();result.set("role",item);result.set("look",l);return result;
    }
    private ObjectNode normalizedForComparison(JsonNode doc,String id){
        var normalized=normalized(doc,id).deepCopy();
        var brand=normalized.path("role").path("brand");
        if(brand instanceof ObjectNode value){
            String city=value.path("cityName").asText();
            String cityCode=BrandCityCodes.code(city);
            if(cityCode!=null)value.put("cityName",BrandCityCodes.name(city)).put("cityCode",cityCode);
        }
        if(normalized.path("look").isObject()){
            var look=(ObjectNode)normalized.path("look");
            String normal=BrandIpContent.activeExpression(look,"normal");
            BrandIpContent.fillOptionalExpressions(look);
            if(!normal.isBlank()&&brand.isObject())((ObjectNode)brand).put("coverAssetId",normal);
        }
        return normalized;
    }
    private Map<String,Object> revision(String id){var rows=db.queryForList("SELECT * FROM brand_ip_revision WHERE character_id=?",id);if(rows.isEmpty()){var fallback=new HashMap<String,Object>();fallback.put("draft_revision",0);fallback.put("state_revision",0);fallback.put("updated_at","");fallback.put("deleted_at",null);return fallback;}return rows.getFirst();}
    private Set<String> deletedIds(){return new HashSet<>(db.queryForList("SELECT character_id FROM brand_ip_revision WHERE deleted_at IS NOT NULL",String.class));}
    private boolean deleted(String id){return revision(id).get("deleted_at")!=null;}
    private void requireActive(String id){
        if(deleted(id))throw ContentService.failure(HttpStatus.CONFLICT,"IP_DELETED");
    }
    private String draftToken(JsonNode doc,String id){return revision(id).get("draft_revision")+":"+RegistrationService.digest(content.encode(normalized(doc,id)));}
    private String stateToken(JsonNode live,String id){var r=BrandIpContent.character(live,id);return revision(id).get("state_revision")+":"+(r==null?"new":r.path("adoptionEnabled").asBoolean()?"listed":"delisted");}
    private void check(String expected,String actual){if(!Objects.equals(expected,actual))throw ContentService.failure(HttpStatus.CONFLICT,"CONTENT_VERSION_CONFLICT");}
    private void touch(String id,boolean state){
        if(db.queryForObject("SELECT COUNT(*) FROM brand_ip_revision WHERE character_id=?",Integer.class,id)==0)db.update("INSERT INTO brand_ip_revision(character_id) VALUES(?)",id);
        db.update("UPDATE brand_ip_revision SET "+(state?"state_revision=state_revision+1":"draft_revision=draft_revision+1")+",updated_at=CURRENT_TIMESTAMP WHERE character_id=?",id);
    }
    public Map<String,Object> detail(String id){access.require("brand:read");return describe(draft(),content.published(),id);}
    private record NestVersions(long version,long publishedVersion) {
        boolean pending(){return version>publishedVersion;}
    }
    private static final NestVersions EMPTY_NEST = new NestVersions(0,0);
    private Map<String,Object> describe(JsonNode doc,JsonNode live,String id){
        var versions=db.query("SELECT draft_version,published_version FROM nest_interaction_workspace WHERE character_id=?",
            (rs,n)->new NestVersions(rs.getLong(1),rs.getLong(2)),id);
        return describe(doc,live,id,versions.isEmpty()?EMPTY_NEST:versions.getFirst());
    }
    private boolean dirty(JsonNode doc,JsonNode live,String id){
        return BrandIpContent.character(live,id)==null || !normalizedForComparison(doc,id).equals(normalizedForComparison(live,id));
    }
    private Map<Long,String> ipCodeByDictId(){
        var map=new LinkedHashMap<Long,String>();
        db.query("SELECT dict_code,dict_value FROM sys_dict_data WHERE dict_type='bird_ip_code' AND status='0'",
            rs->{map.put(rs.getLong(1),rs.getString(2));});
        return map;
    }
    private Long resolveDictId(JsonNode r, Map<Long,String> dictById){
        if(r.hasNonNull("ipCodeDictId")&&r.get("ipCodeDictId").isIntegralNumber()){
            long id=r.get("ipCodeDictId").longValue();
            if(id>0&&dictById.containsKey(id))return id;
        }
        String stored=r.path("code").asText("").strip();
        if(!stored.isEmpty()){
            for(var e:dictById.entrySet()){
                if(e.getValue()!=null&&e.getValue().equalsIgnoreCase(stored))return e.getKey();
            }
        }
        return null;
    }
    private String resolveCode(JsonNode r, Map<Long,String> dictById){
        if(r.hasNonNull("ipCodeDictId")&&r.get("ipCodeDictId").isIntegralNumber()){
            String live=dictById.get(r.get("ipCodeDictId").longValue());
            if(live!=null)return live;
        }
        return r.path("code").asText("").strip();
    }
    private Map<String,Object> describe(JsonNode doc,JsonNode live,String id,NestVersions nest){
        var dictById=ipCodeByDictId();
        var r=role(doc,id);var l=look(doc,r);var released=BrandIpContent.character(live,id);
        Long ipCodeDictId=resolveDictId(r,dictById);
        String resolvedCode=resolveCode(r,dictById);
        var out=new LinkedHashMap<String,Object>();out.put("id",id);out.put("code",resolvedCode);out.put("ipCodeDictId",ipCodeDictId);out.put("name",r.path("name").asText());out.put("description",r.path("description").asText());
        var brand=r.path("brand");
        String city=brand.path("cityName").asText(), cityCode=BrandCityCodes.code(city);
        out.put("city",displayCity(city));
        out.put("cityCode",cityCode==null?brand.path("cityCode").asText():cityCode);
        out.put("coverAssetId",brand.path("coverAssetId").asText());
        out.put("turnaroundAssetId",brand.path("turnaroundAssetId").asText(null));
        out.put("backgroundAssetId",r.path("backgroundAssetId").asText(null));
        out.put("status",released==null?"new":released.path("adoptionEnabled").asBoolean()?"listed":"delisted");
        out.put("dirty",released==null);
        out.put("nest",nest);
        if(released!=null){
            var online=normalizedForComparison(live,id);
            var current=normalizedForComparison(doc,id);
            out.put("dirty",!online.equals(current));
            var oldBrand=released.path("brand");
            var oldLook=look(live,released);
            out.put("official",Map.of(
                "name",released.path("name").asText(),"city",displayCity(oldBrand.path("cityName").asText()),
                "description",released.path("description").asText(""),
                "avatarAssetId",BrandIpContent.activeExpression(oldLook,"normal"),
                "turnaroundAssetId",oldBrand.path("turnaroundAssetId").asText(""),
                "backgroundAssetId",released.path("backgroundAssetId").asText(""),
                "expressionsChanged",!current.at("/look/expressions").equals(online.at("/look/expressions"))
                    || !current.at("/look/slots").equals(online.at("/look/slots")),
                "animationChanged",!current.at("/look/animation").equals(online.at("/look/animation"))));
        }
        var rev=revision(id);
        Object deletedAt=rev.get("deleted_at");
        out.put("draftVersion",draftToken(doc,id));out.put("stateVersion",stateToken(live,id));out.put("updatedAt",Objects.toString(rev.get("updated_at"),""));
        out.put("deleted",deletedAt!=null);out.put("deletedAt",deletedAt==null?"":deletedAt.toString());
        var expressions=new ArrayList<Map<String,Object>>();int count=0;
        for(int i=0;i<BrandIpContent.STATES.size();i++){
            String type=BrandIpContent.STATES.get(i);String asset=l==null?"":l.path("slots").path(type).asText();
            var meta=l==null?null:l.path("expressions").path(type);
            if(meta!=null&&meta.has("assetId"))asset=meta.path("assetId").asText();
            if(!asset.isBlank())count++;
            boolean listed=!asset.isBlank()&&(meta==null||meta.path("listed").asBoolean(true));
            expressions.add(Map.of("listed",listed,"type",type,"id",meta!=null&&meta.hasNonNull("id")?meta.get("id").asText():expressionId(r.path("defaultAppearanceId").asText(),type),"name",meta!=null&&meta.hasNonNull("name")?meta.get("name").asText():NAMES.get(i),"assetId",asset));
        }
        out.put("animationEditingEnabled",content.animationEditing());
        out.put("mainAssetId",expressions.stream().map(e->(String)e.get("assetId")).filter(asset->!asset.isBlank()).findFirst().orElse(""));out.put("expressions",expressions);out.put("configured",count);out.put("animation",l==null?null:l.get("animation"));
        out.put("mappedEntities",db.queryForObject("SELECT COUNT(*) FROM content_entity WHERE character_id=?",Integer.class,id));
        out.put("unmappedEntities",resolvedCode.isEmpty()?0:db.queryForObject("SELECT COUNT(*) FROM bird b LEFT JOIN content_entity e ON e.bird_id=b.id WHERE e.bird_id IS NULL AND b.ip_code=?",Integer.class,resolvedCode));
        return out;
    }
    public Map<String,Object> list(String query,String city,String status,String brandIpId,int page,int size){
        return list(query,city,status,brandIpId,"",page,size);
    }
    public Map<String,Object> list(String query,String city,String status,String brandIpId,String deleted,int page,int size){
        return list(query,city,status,brandIpId,deleted,page,size,false,false);
    }
    public Map<String,Object> list(String query,String city,String status,String brandIpId,String deleted,int page,int size,
                                  boolean dirtyOnly,boolean nestPending){
        access.require("brand:read");
        var versions=new HashMap<String,NestVersions>();
        db.query("SELECT character_id,draft_version,published_version FROM nest_interaction_workspace",
            rs->{versions.put(rs.getString(1),new NestVersions(rs.getLong(2),rs.getLong(3)));});
        var d=draft();var live=content.published();var items=new ArrayList<Map<String,Object>>();var cities=new TreeSet<String>();
        cities.addAll(BrandCityCodes.names());
        Set<String> deletedSet=deletedIds();
        String deletedMode=Objects.toString(deleted,"").trim().toLowerCase(Locale.ROOT);
        String needle=Objects.toString(query,"").trim().toLowerCase(Locale.ROOT);
        String cityFilter=displayCity(Objects.toString(city,""));
        String exactId=Objects.toString(brandIpId,"");
        int deletedCount=0;
        var matching=new ArrayList<String>();
        var usedCodes=new LinkedHashMap<String,String>();
        var dictById=ipCodeByDictId();
        for(var r:d.path("characters")){
            String id=r.path("id").asText(),c=displayCity(r.path("brand").path("cityName").asText());if(!c.isBlank())cities.add(c);
            String liveCode=resolveCode(r,dictById);
            usedCodes.put(id,liveCode);
            boolean isDeleted=deletedSet.contains(id);
            if(isDeleted)deletedCount++;
            if(!exactId.isEmpty()){
                if(!exactId.equals(id))continue;
            }else if("only".equals(deletedMode)){
                if(!isDeleted)continue;
            }else if(!"all".equals(deletedMode)){
                if(isDeleted)continue;
            }
            var published=BrandIpContent.character(live,id);String currentStatus=published==null?"new":published.path("adoptionEnabled").asBoolean()?"listed":"delisted";
            if(nestPending && !versions.getOrDefault(id,EMPTY_NEST).pending())continue;
            if(dirtyOnly && !dirty(d,live,id))continue;
            if((needle.isEmpty()||(r.path("name").asText()+" "+liveCode+" "+id).toLowerCase(Locale.ROOT).contains(needle))&&(cityFilter.isEmpty()||cityFilter.equals(c))&&(status==null||status.isEmpty()||status.equals(currentStatus)))matching.add(id);
        }
        size=Math.max(1,Math.min(100,size));int from=(int)Math.min(matching.size(),(long)Math.max(0,page-1)*size);
        for(String id:matching.subList(from,Math.min(matching.size(),from+size)))items.add(describe(d,live,id,versions.getOrDefault(id,EMPTY_NEST)));
        return Map.of("items",items,"total",matching.size(),"cities",cities,"deletedCount",deletedCount,"codesById",usedCodes);
    }
    private static String displayCity(String city) {
        return BrandCityCodes.code(city)==null?city:BrandCityCodes.name(city);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> create(JsonNode input){
        var actor=access.require("brand:edit");var workspace=lock();var d=lockedDraft(workspace);
        if(!(input instanceof ObjectNode body))throw ContentRules.fail("CONTENT_OBJECT_REQUIRED");
        if(body.has("requestId") && !body.get("requestId").isTextual())throw ContentRules.fail("INVALID_REQUEST_ID");
        var fields=body.deepCopy();
        String request=fields.path("requestId").asText(null);
        fields.remove("requestId");
        String hash=RegistrationService.digest("brand-create:"+content.encode(fields));
        if(request!=null){
            var prior=content.replay(actor.id(),request,hash);
            if(prior!=null)return describe(d,content.published(),(String)prior.get("id"));
        }
        if(d.path("characters").size()>=500)throw ContentRules.fail("CONTENT_TOO_LARGE");
        String id=keys.randomKey(16),lookId=keys.randomKey(16);var r=d.withArray("characters").addObject();r.put("id",id).put("code","").put("name","未命名 IP").put("description","").put("defaultAppearanceId",lookId).put("adoptionEnabled",false);
        var l=d.withArray("appearances").addObject();l.put("id",lookId).put("characterId",id).put("name","默认造型").put("price",0).put("available",true);l.putObject("slots");
        var live=content.published();
        var avatar=fields.remove("avatarAssetId");
        if(avatar!=null && !avatar.isTextual())throw ContentRules.fail("INVALID_ASSET_ID");
        if(avatar!=null && !avatar.asText("").isBlank()){
            if(fields.has("expressions"))throw ContentRules.fail("INVALID_EXPRESSION_STATE");
            var entries=fields.putArray("expressions");
            for(String type:BrandIpContent.STATES){
                boolean normal="normal".equals(type);
                entries.addObject().put("id",expressionId(lookId,type)).put("type",type)
                    .put("name",NAMES.get(BrandIpContent.STATES.indexOf(type)))
                    .put("assetId",normal?avatar.asText():"").put("listed",normal);
            }
        }
        apply(d,live,id,fields,true);
        write(d);touch(id,false);content.audit(actor,"BRAND_IP_CREATE",id);
        if(request!=null)db.update("INSERT INTO content_command(actor_id,request_id,payload_hash,result_json) VALUES(?,?,?,?)",
            actor.id(),content.requestKey(request),hash,content.encode(Map.of("id",id)));
        return describe(d,live,id);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> save(String id,String expected,JsonNode input){
        var actor=access.require("brand:edit");var workspace=lock();var d=lockedDraft(workspace);var live=content.published();
        requireActive(id);check(expected,draftToken(d,id));apply(d,live,id,input,false);write(d);touch(id,false);content.audit(actor,"BRAND_IP_SAVE",id);return describe(d,live,id);
    }
    private void write(JsonNode d){String value=content.encode(d);if(value.length()>2000000)throw ContentRules.fail("CONTENT_TOO_LARGE");db.update("UPDATE content_workspace SET draft=?,version=version+1 WHERE id=1",value);}
    private void apply(ObjectNode d,JsonNode live,String id,JsonNode input,boolean creating){
        ContentRules.fields(input,"name","description","city","coverAssetId","turnaroundAssetId","backgroundAssetId","expressions","code","ipCodeDictId","animation");var r=(ObjectNode)role(d,id);var l=(ObjectNode)look(d,r);
        if(input.has("backgroundAssetId")){
            var background=input.get("backgroundAssetId");
            if(background.isNull()){
                r.remove("backgroundAssetId");
            }else{
                ContentRules.asset(background,new HashSet<>());
                var asset=content.assetRow(background.asText());
                if(!Set.of("image/png","image/jpeg","image/webp").contains(Objects.toString(asset.get("mime"),"")))throw ContentRules.fail("ASSET_TYPE_MISMATCH");
                r.put("backgroundAssetId",background.asText());
            }
        }
        if(input.has("animation")&&!Objects.equals(input.get("animation"),l.path("animation"))){
            if(input.hasNonNull("animation")||l.hasNonNull("animation")){
                content.requireAnimationEditing();
                if(input.hasNonNull("animation")){
                    var anim=input.get("animation");
                    ContentRules.animation(anim,new HashSet<>(),new HashSet<>());
                    l.set("animation",anim.deepCopy());
                }else l.remove("animation");
            }
        }
        String name=ContentRules.string(input,"name",60);r.put("name",name);
        var dictById=ipCodeByDictId();
        String previousCode=r.path("code").asText("");
        if(input.has("ipCodeDictId")){
            var dictNode=input.get("ipCodeDictId");
            if(dictNode==null||dictNode.isNull()||(dictNode.isTextual()&&dictNode.asText().isBlank())||(dictNode.isNumber()&&dictNode.longValue()<=0)){
                r.remove("ipCodeDictId");
                r.put("code","");
            }else{
                long dictId;
                try{dictId=dictNode.isIntegralNumber()?dictNode.longValue():Long.parseLong(dictNode.asText().strip());}
                catch(Exception e){throw ContentRules.fail("INVALID_IP_CODE_DICT_ID");}
                String dictValue=dictById.get(dictId);
                if(dictValue==null||dictValue.isBlank())throw ContentRules.fail("INVALID_IP_CODE_DICT_ID");
                ContentRules.requireAvailableCharacterCode(d,id,dictValue);
                r.put("ipCodeDictId",dictId);
                r.put("code",dictValue);
            }
        }else if(input.has("code")){
            String rawCode=input.path("code").asText("").strip();
            if(rawCode.isEmpty()){
                r.remove("ipCodeDictId");
                r.put("code","");
            }else{
                Long matchedId=null;
                String matchedValue=null;
                for(var e:dictById.entrySet()){
                    if(e.getValue()!=null&&e.getValue().equalsIgnoreCase(rawCode)){matchedId=e.getKey();matchedValue=e.getValue();break;}
                }
                if(matchedId!=null){
                    ContentRules.requireAvailableCharacterCode(d,id,matchedValue);
                    r.put("ipCodeDictId",matchedId);
                    r.put("code",matchedValue);
                }else{
                    String code=ContentRules.id(input,"code");
                    if(creating||!previousCode.equals(code)){
                        ContentRules.requireAvailableCharacterCode(d,id,code);
                        r.remove("ipCodeDictId");
                        r.put("code",code);
                    }
                }
            }
        }
        String description=input.path("description").asText(r.path("description").asText(""));if(description.length()>500)throw ContentRules.fail("INVALID_DESCRIPTION");r.put("description",description);
        var previousBrand=r.path("brand");
        String previousCity=previousBrand.path("cityName").asText();
        String city=BrandCityCodes.name(input.path("city").asText(previousCity));
        if(city.length()>60||city.codePoints().anyMatch(Character::isISOControl))throw ContentRules.fail("INVALID_CITY");
        String cityCode=BrandCityCodes.code(city);
        if(city.isEmpty()){
            cityCode="";
        }else if(cityCode==null){
            cityCode=city.equals(BrandCityCodes.name(previousCity))?previousBrand.path("cityCode").asText():"";
            if(cityCode.isBlank())cityCode="city_"+RegistrationService.digest(city).substring(0,15);
        }
        String previousCover=previousBrand.path("coverAssetId").asText();
        String previousTurnaround=previousBrand.path("turnaroundAssetId").asText("");
        var b=r.putObject("brand");b.put("cityName",city).put("cityCode",cityCode);
        String cover=previousCover;
        String requestedCover=input.path("coverAssetId").asText("");
        if(!requestedCover.isEmpty()){ContentRules.asset(input.get("coverAssetId"),new HashSet<>());content.assetRow(requestedCover);}
        b.put("coverAssetId",requestedCover.isEmpty()?cover:requestedCover);
        if(input.has("turnaroundAssetId")){
            var turnaround=input.get("turnaroundAssetId");
            if(!turnaround.isNull()&&!turnaround.asText("").isEmpty()){
                ContentRules.asset(turnaround,new HashSet<>());
                var asset=content.assetRow(turnaround.asText());
                if(!Set.of("image/png","image/jpeg","image/webp").contains(Objects.toString(asset.get("mime"),"")))throw ContentRules.fail("ASSET_TYPE_MISMATCH");
                b.put("turnaroundAssetId",turnaround.asText());
            }
        }else if(!previousTurnaround.isEmpty()){
            b.put("turnaroundAssetId",previousTurnaround);
        }
        if(input.has("expressions")){
            var entries=ContentRules.array(input,"expressions",10);
            if(entries.size()!=10)throw ContentRules.fail("EXPRESSION_STATES_REQUIRED");
            var old=l.path("expressions");
            var metadata=l.objectNode();
            var slots=l.objectNode();
            Set<String> seen=new HashSet<>();
            Map<String,String> active=new LinkedHashMap<>();
            Map<String,JsonNode> byType=new HashMap<>();
            for(var e:entries){
                ContentRules.fields(e,"id","type","name","assetId","listed");
                String type=e.path("type").asText();
                if(!BrandIpContent.STATES.contains(type)||!seen.add(type))throw ContentRules.fail("INVALID_EXPRESSION_STATE");
                byType.put(type,e);
            }
            for(String type:BrandIpContent.STATES){
                var e=byType.get(type);
                String expected=old.path(type).path("id").asText(expressionId(l.path("id").asText(),type));
                if(!expected.equals(e.path("id").asText()))throw ContentRules.fail("EXPRESSION_ID_IMMUTABLE");
                String asset=e.path("assetId").asText("");
                if(!asset.isEmpty()){ContentRules.asset(e.get("assetId"),new HashSet<>());content.assetRow(asset);}
                if(e.has("listed"))ContentRules.bool(e,"listed");
                boolean listed=!asset.isEmpty()&&e.path("listed").asBoolean(true);
                metadata.putObject(type).put("id",expected).put("name",ContentRules.string(e,"name",60)).put("assetId",asset).put("listed",listed);
                if(listed)active.put(type,asset);
            }
            String fallback=active.getOrDefault("normal",active.values().stream().findFirst().orElse(""));
            for(String type:BrandIpContent.STATES)slots.put(type,active.getOrDefault(type,fallback));
            l.set("expressions",metadata);
            l.set("slots",slots);
            b.put("coverAssetId",fallback);
        }
    }
    private void validateCity(JsonNode d,String id){
        if(role(d,id).path("brand").path("cityName").asText().isBlank())throw ContentRules.fail("IP_CITY_REQUIRED");
    }
    // The inner publication joins this transaction. Read the latest committed version after taking the workspace lock.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> action(String id,String action,String draftVersion,String stateVersion,String requestId,String releaseId){
        if(action==null||!Set.of("publish","list","delist","rollback","restore").contains(action))throw ContentRules.fail("INVALID_IP_ACTION");
        var actor=access.require(switch(action){case "list","delist"->"brand:status";case "rollback"->"brand:rollback";case "restore"->"brand:edit";default->"brand:publish";});
        var work=lock();var d=lockedDraft(work);var live=content.published();role(d,id);
        String hash=RegistrationService.digest(content.encode(Arrays.asList("brand-command",id,action,draftVersion,stateVersion,releaseId)));
        var replay=content.replay(actor.id(),requestId,hash);if(replay!=null)return replay;
        if(action.equals("restore")){
            if(!deleted(id))throw ContentService.failure(HttpStatus.CONFLICT,"CONTENT_VERSION_CONFLICT");
            check(draftVersion,draftToken(d,id));
            if(db.queryForObject("SELECT COUNT(*) FROM brand_ip_revision WHERE character_id=?",Integer.class,id)==0)db.update("INSERT INTO brand_ip_revision(character_id) VALUES(?)",id);
            db.update("UPDATE brand_ip_revision SET deleted_at=NULL,draft_revision=draft_revision+1,updated_at=CURRENT_TIMESTAMP WHERE character_id=?",id);
            content.audit(actor,"BRAND_IP_RESTORE",id);
            Map<String,Object> result=Map.of("restored",true,"id",id);
            db.update("INSERT INTO content_command(actor_id,request_id,payload_hash,result_json) VALUES(?,?,?,?)",actor.id(),content.requestKey(requestId),hash,content.encode(result));
            return result;
        }
        requireActive(id);
        check(stateVersion,stateToken(live,id));
        boolean first=BrandIpContent.character(live,id)==null;
        if(action.equals("publish")||(action.equals("list")&&first)){check(draftVersion,draftToken(d,id));validateCity(d,id);}
        if(action.equals("rollback")){check(draftVersion,draftToken(d,id));if(db.queryForObject("SELECT COUNT(*) FROM brand_ip_history WHERE character_id=? AND release_id=?",Integer.class,id,releaseId)==0)throw ContentRules.fail("IP_HISTORY_NOT_FOUND");}
        // Inner release command has its own request ID; the external receipt captures per-IP tokens.
        var result=content.publishBrandIp(((Number)work.get("version")).longValue(),keys.randomKey(16),id,action,releaseId);
        touch(id,true);
        if(action.equals("publish")||(action.equals("list")&&first))touch(id,false);
        db.update("INSERT INTO brand_ip_history(character_id,release_id,action,actor_id) VALUES(?,?,?,?)",id,result.get("releaseId"),action,actor.id());
        db.update("INSERT INTO content_command(actor_id,request_id,payload_hash,result_json) VALUES(?,?,?,?)",actor.id(),content.requestKey(requestId),hash,content.encode(result));
        return result;
    }
    public List<Map<String,Object>> combinedHistory(String id){
        access.require("brand:audit");role(draft(),id);
        return ContentService.apiRows(db.queryForList("""
            SELECT h.id,h.release_id,h.action,h.created_at,u.nick_name FROM brand_ip_history h
            LEFT JOIN sys_user u ON u.user_id=h.actor_id WHERE h.character_id=?
            UNION ALL
            SELECT oper_id,NULL,'nest_publish',oper_time,oper_name FROM sys_oper_log
            WHERE title='NEST_PUBLISH' AND oper_param=? AND status=0
            ORDER BY created_at DESC LIMIT 50
            """,id,id));
    }
    public List<Map<String,Object>> history(String id){access.require("brand:audit");role(draft(),id);return ContentService.apiRows(db.queryForList("SELECT h.id,h.release_id,h.action,h.created_at,u.nick_name FROM brand_ip_history h LEFT JOIN sys_user u ON u.user_id=h.actor_id WHERE character_id=? ORDER BY h.id DESC LIMIT 50",id));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> preview(String id){
        access.require("brand:preview");var d=lockedDraft(lock());validateCity(d,id);
        return content.previewDocument(BrandIpContent.merge(content.published(),BrandIpContent.publishableDraft(d,id),id,null));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void delete(String id,String expected){
        var actor=access.require("brand:edit");var workspace=lock();var d=lockedDraft(workspace);check(expected,draftToken(d,id));
        role(d,id);requireActive(id);
        var published=BrandIpContent.character(content.published(),id);
        if(published!=null&&published.path("adoptionEnabled").asBoolean())throw ContentRules.fail("PUBLISHED_ITEM_CANNOT_BE_DELETED");
        if(shop.hasExplicitBrandIpLink(id))throw ContentService.failure(HttpStatus.CONFLICT,"BRAND_IP_LINKED_TO_SHOP_PRODUCTS");
        boolean hasHistory=published!=null||db.queryForObject("SELECT COUNT(*) FROM brand_ip_history WHERE character_id=?",Integer.class,id)>0;
        if(hasHistory){
            if(db.queryForObject("SELECT COUNT(*) FROM brand_ip_revision WHERE character_id=?",Integer.class,id)==0)db.update("INSERT INTO brand_ip_revision(character_id) VALUES(?)",id);
            db.update("UPDATE brand_ip_revision SET deleted_at=CURRENT_TIMESTAMP,draft_revision=draft_revision+1,updated_at=CURRENT_TIMESTAMP WHERE character_id=?",id);
            content.audit(actor,"BRAND_IP_SOFT_DELETE",id);
            return;
        }
        if(db.queryForObject("SELECT COUNT(*) FROM content_entity WHERE character_id=?",Integer.class,id)>0)throw ContentRules.fail("IP_HAS_MAPPED_ENTITIES");
        for(var a:d.path("accessories"))for(var fit:a.path("compatible"))if(fit.path("characterId").asText().equals(id))throw ContentRules.fail("ASSET_STILL_REFERENCED");
        for(String group:List.of("characters","appearances")){var arr=d.withArray(group);for(int i=arr.size()-1;i>=0;i--)if((group.equals("characters")?arr.get(i).path("id").asText().equals(id):arr.get(i).path("characterId").asText().equals(id)))arr.remove(i);}
        write(d);content.audit(actor,"BRAND_IP_DELETE_DRAFT",id);
    }
}
