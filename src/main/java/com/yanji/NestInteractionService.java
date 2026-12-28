package com.yanji;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.text.Normalizer;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NestInteractionService {
    private static final Set<String> COMPANION = Set.of("awake_idle","fall_asleep","sleep_idle","wake_up");
    private static final List<String> SLEEP_COMBO = List.of("fall_asleep","sleep_idle","wake_up");
    private static final Set<String> TRIGGERS = Set.of("feed","water","foot_tap","adopt_success");
    private final JdbcTemplate db;
    private final ContentService content;
    private final AdminAccess access;

    public NestInteractionService(JdbcTemplate db, ContentService content, AdminAccess access) {
        this.db=db; this.content=content; this.access=access;
    }
    public record View(String characterId,long version,long publishedVersion,JsonNode actions) {}
    public record DraftView(String characterId,long version,long publishedVersion,JsonNode actions,JsonNode publishedActions) {}
    public DraftView compareDraft(String id){
        access.require("brand:read");
        requireRole(id,false);
        var s=snapshot(id,false);
        return new DraftView(id,s.version(),s.published(),stripRetired(s.draft()),stripRetired(s.live()));
    }
    private record Snapshot(long version,long published,JsonNode draft,JsonNode live) {}
    private record Asset(String url,String mime,int width,int height,String sha) {}
    private Snapshot snapshot(String id, boolean lock) {
        var rows=db.query("SELECT draft_version,published_version,draft_json,published_json FROM nest_interaction_workspace WHERE character_id=?"+(lock?" FOR UPDATE":""),
            (rs,n)->new Snapshot(rs.getLong(1),rs.getLong(2),content.parse(rs.getString(3)),rs.getString(4)==null?null:content.parse(rs.getString(4))),id);
        return rows.isEmpty()?new Snapshot(0,0,content.parse("[]"),null):rows.getFirst();
    }
    private JsonNode draftContent(boolean lock) {
        return content.parse(db.queryForObject(
            "SELECT draft FROM content_workspace WHERE id=1" + (lock ? " FOR UPDATE" : ""), String.class));
    }

    private void requireRole(String id, boolean lock) {
        if(BrandIpContent.character(draftContent(lock),id)==null)throw ContentService.failure(HttpStatus.NOT_FOUND,"CHARACTER_NOT_FOUND");
    }
    private void requireWritable(String id){
        requireRole(id,true);
        if(db.queryForObject("SELECT COUNT(*) FROM brand_ip_revision WHERE character_id=? AND deleted_at IS NOT NULL",Integer.class,id)>0)
            throw ContentService.failure(HttpStatus.CONFLICT,"IP_DELETED");
    }
    private void checkVersion(Long expected, long current) {
        if(expected==null)throw invalid("NEST_VERSION_REQUIRED");
        if(expected!=current)throw ContentService.failure(HttpStatus.CONFLICT,"NEST_VERSION_CONFLICT");
    }
    private static RegistrationService.Failure invalid(String code) {return ContentService.failure(HttpStatus.BAD_REQUEST,code);}
    public View draft(String id) {
        access.require("brand:read");
        requireRole(id,false);
        return draftView(id,snapshot(id,false));
    }
    private ArrayNode stripRetired(JsonNode actions) {
        var result=(ArrayNode)content.parse("[]");
        if(actions!=null && actions.isArray())for(var row:actions)if(!"head_pat".equals(row.path("actionCode").asText("")))result.add(row);
        return result;
    }
    private View draftView(String id,Snapshot s){return new View(id,s.version(),s.published(),stripRetired(s.draft()));}

    @Transactional public View save(String id,Long expected,JsonNode actions) {
        var actor=access.require("brand:edit");
        requireWritable(id);
        var previous=snapshot(id,true);
        checkVersion(expected,previous.version());
        ArrayNode normalized=normalize(actions,false);
        if(normalized.equals(previous.draft()))return draftView(id,previous);
        long next=previous.version()+1;
        if(previous.version()==0)db.update("INSERT INTO nest_interaction_workspace(character_id,draft_version,draft_json) VALUES(?,?,?)",id,next,content.encode(normalized));
        else db.update("UPDATE nest_interaction_workspace SET draft_version=?,draft_json=? WHERE character_id=?",next,content.encode(normalized),id);
        content.audit(actor,"NEST_DRAFT_SAVE",id);
        return new View(id,next,previous.published(),normalized);
    }

    @Transactional public View publish(String id,Long expected) {
        var actor=access.require("brand:publish");
        requireWritable(id);
        var previous=snapshot(id,true);
        checkVersion(expected,previous.version());
        if(previous.version()==0)throw invalid("NEST_DRAFT_EMPTY");
        if(previous.published()==previous.version())return draftView(id,previous);
        var live=normalize(previous.draft(),true);
        String liveJson=content.encode(live);
        db.update("UPDATE nest_interaction_workspace SET published_version=?,published_json=? WHERE character_id=?",previous.version(),liveJson,id);
        db.update("INSERT INTO nest_interaction_history(character_id,version,actions_json,actor_id) VALUES(?,?,?,?)",id,previous.version(),liveJson,actor.id());
        content.audit(actor,"NEST_PUBLISH",id);
        return new View(id,previous.version(),previous.version(),stripRetired(previous.draft()));
    }

    public List<Map<String,Object>> history(String id) {
        access.require("brand:read");
        requireRole(id,false);
        var rows=db.queryForList(
            "SELECT h.id,h.version,h.actions_json,h.created_at,u.nick_name FROM nest_interaction_history h LEFT JOIN sys_user u ON u.user_id=h.actor_id WHERE h.character_id=? ORDER BY h.id DESC LIMIT 30",
            id);
        var result=new ArrayList<Map<String,Object>>(rows.size());
        for(var row:ContentService.apiRows(rows)){
            var item=new LinkedHashMap<String,Object>();
            item.put("id",row.get("id"));
            item.put("version",row.get("version"));
            item.put("created_at",row.get("created_at"));
            item.put("nick_name",row.get("nick_name"));
            Object raw=row.get("actions_json");
            item.put("actions",raw==null?content.parse("[]"):stripRetired(content.parse(String.valueOf(raw))));
            result.add(item);
        }
        return result;
    }

    @Transactional public View restoreToDraft(String id,Long expected,Long historyId) {
        var actor=access.require("brand:edit");
        requireWritable(id);
        var previous=snapshot(id,true);
        checkVersion(expected,previous.version());
        if(historyId==null)throw invalid("NEST_HISTORY_NOT_FOUND");
        var rows=db.query("SELECT actions_json FROM nest_interaction_history WHERE id=? AND character_id=?",
            (rs,n)->rs.getString(1),historyId,id);
        if(rows.isEmpty())throw ContentService.failure(HttpStatus.NOT_FOUND,"NEST_HISTORY_NOT_FOUND");
        ArrayNode normalized=normalize(content.parse(rows.getFirst()),false);
        long next=previous.version()+1;
        if(previous.version()==0)db.update("INSERT INTO nest_interaction_workspace(character_id,draft_version,draft_json) VALUES(?,?,?)",id,next,content.encode(normalized));
        else db.update("UPDATE nest_interaction_workspace SET draft_version=?,draft_json=? WHERE character_id=?",next,content.encode(normalized),id);
        content.audit(actor,"NEST_DRAFT_RESTORE",id);
        return new View(id,next,previous.published(),normalized);
    }
    public View live(String id) {
        var s=snapshot(id,false);
        if(s.live()==null || BrandIpContent.character(content.published(),id)==null)throw ContentService.failure(HttpStatus.NOT_FOUND,"NEST_NOT_PUBLISHED");
        return new View(id,s.published(),s.published(),stripRetired(s.live()));
    }

    public record Backgrounds(long version, JsonNode images) {}

    private Backgrounds backgrounds(String id) {
        var rows = db.query("SELECT version,images_json FROM nest_background_candidates WHERE character_id=?",
            (rs,n) -> new Backgrounds(rs.getLong(1), content.parse(rs.getString(2))), id);
        return rows.isEmpty() ? new Backgrounds(0, content.parse("[]")) : rows.getFirst();
    }

    public Backgrounds previewBackgrounds(String id) {
        var configured = backgrounds(id);
        if (configured.images().isEmpty()) return configured;
        // Delisting stops new adoptions and keeps resources available for existing pets; never expose unpublished draft IPs.
        if (BrandIpContent.character(content.published(), id) != null) return configured;
        return new Backgrounds(0, content.parse("[]"));
    }

    public Backgrounds adminBackgrounds(String id) {
        access.require("brand:read");
        requireRole(id,false);
        return backgrounds(id);
    }

    @Transactional public Backgrounds saveBackgrounds(String id, Long version, List<String> ids) {
        var actor = access.require("brand:edit");
        requireWritable(id);
        var old = backgrounds(id);
        checkVersion(version,old.version());
        if (ids == null || ids.size() > 64 || new HashSet<>(ids).size() != ids.size()) throw invalid("INVALID_BACKGROUND_LIST");
        var images = (ArrayNode)content.parse("[]");
        for (String assetId : ids) {
            if (assetId == null) throw invalid("NEST_ASSET_ID_INVALID");
            var item = images.addObject();
            item.put("imageId",assetId);
            attach(item,item,"image",false,new HashMap<>());
        }
        if (images.equals(old.images())) return old;
        long next = old.version()+1;
        if (old.version()==0) db.update("INSERT INTO nest_background_candidates(character_id,version,images_json) VALUES(?,?,?)",id,next,content.encode(images));
        else db.update("UPDATE nest_background_candidates SET version=?,images_json=? WHERE character_id=?",next,content.encode(images),id);
        content.audit(actor,"NEST_BACKGROUND_SAVE",id);
        return new Backgrounds(next,images);
    }

    private ArrayNode normalize(JsonNode source,boolean publishing) {
        if(source==null||!source.isArray()||source.size()>128)throw invalid("NEST_ACTIONS_INVALID");
        var result=(ArrayNode)content.parse("[]");
        Set<String> names=new HashSet<>(),codes=new HashSet<>(),claimedTriggers=new HashSet<>();
        Map<String,Asset> assets=new HashMap<>();
        for(var row:source){
            String code=row.path("actionCode").asText(""),group=row.path("group").asText("");
            if("head_pat".equals(code))continue;
            String expectedGroup=COMPANION.contains(code)?"daily":
                ("eat".equals(code)||"drink".equals(code)||code.matches("food-[0-9a-f]{32}"))?"food":
                ("angry".equals(code)||code.matches("emotion-[0-9a-f]{32}"))?"emotion":
                (("food".equals(group)||"emotion".equals(group))&&code.matches("[a-z][a-z0-9_-]{1,47}"))?group:null;
            if(!group.equals(expectedGroup)||!codes.add(code))throw invalid("NEST_ACTION_CODE_INVALID");
            String name=Normalizer.normalize(row.path("name").asText(""),Normalizer.Form.NFKC).strip();
            if(!row.path("name").isTextual()||name.isEmpty()||name.codePointCount(0,name.length())>20||name.codePoints().anyMatch(Character::isISOControl)||!names.add(name.toLowerCase(Locale.ROOT)))throw invalid("NEST_ACTION_NAME_INVALID");
            if(!row.path("sound").isBoolean()||!row.path("enabled").isBoolean())throw invalid("NEST_ACTION_FLAGS_INVALID");
            boolean enabled=row.get("enabled").asBoolean();
            ObjectNode out=(ObjectNode)content.parse("{}");
            out.put("actionCode",code).put("group",group).put("name",name).put("sound",row.get("sound").asBoolean()).put("enabled",enabled);
            Asset video=attach(row,out,"video",true,assets),first=attach(row,out,"firstFrame",false,assets),last=attach(row,out,"lastFrame",false,assets);
            for(Asset frame:Arrays.asList(first,last))if(video!=null&&frame!=null&&(video.width()!=frame.width()||video.height()!=frame.height()))throw invalid("NEST_FRAME_DIMENSIONS_INVALID");
            out.put("videoCode",video==null?null:"vid_"+video.sha());
            var triggersNode=row.get("triggers");
            if(triggersNode!=null && !triggersNode.isNull()){
                if(!triggersNode.isArray())throw invalid("NEST_TRIGGER_INVALID");
                ArrayNode cleanTriggers=(ArrayNode)content.parse("[]");
                Set<String> seenOnRow=new HashSet<>();
                for(var t:triggersNode){
                    String key=t.isTextual()?t.asText():"";
                    if(!TRIGGERS.contains(key)||!seenOnRow.add(key)||!claimedTriggers.add(key))throw invalid("NEST_TRIGGER_INVALID");
                    cleanTriggers.add(key);
                }
                if(!cleanTriggers.isEmpty())out.set("triggers",cleanTriggers);
            }
            if(publishing && enabled && (video==null||first==null||last==null))throw invalid("NEST_ACTIVE_MEDIA_INCOMPLETE");
            if(!publishing || enabled)result.add(out);
        }
        if(publishing && !result.isEmpty()){
            Set<String> enabledCodes=new HashSet<>();
            for(var item:result)enabledCodes.add(item.path("actionCode").asText(""));
            if(!enabledCodes.contains("awake_idle"))throw invalid("NEST_AWAKE_IDLE_REQUIRED");
            long sleepEnabled=SLEEP_COMBO.stream().filter(enabledCodes::contains).count();
            if(sleepEnabled>0 && sleepEnabled<SLEEP_COMBO.size())throw invalid("NEST_SLEEP_COMBO_INCOMPLETE");
        }
        return result;
    }
    private Asset attach(JsonNode row,ObjectNode out,String key,boolean video,Map<String,Asset> cache) {
        var node=row.get(key+"Id");
        if(node==null||node.isNull()){out.putNull(key+"Id").putNull(key+"Url");return null;}
        String id=node.asText();
        if(!id.matches("[0-9a-f]{32}"))throw invalid("NEST_ASSET_ID_INVALID");
        Asset asset=cache.computeIfAbsent(id,k->{
            var rows=db.query("SELECT url,mime,width,height,sha256 FROM public_operational_upload WHERE id=? AND status='READY'",
                (rs,n)->new Asset(rs.getString(1),rs.getString(2),rs.getInt(3),rs.getInt(4),rs.getString(5)),k);
            if(rows.isEmpty())throw invalid("NEST_ASSET_NOT_READY");
            return rows.getFirst();
        });
        if(video?!asset.mime().equals("video/mp4"):!Set.of("image/webp","image/png","image/jpeg").contains(asset.mime()))throw invalid("NEST_ASSET_KIND_INVALID");
        out.put(key+"Id",id).put(key+"Url",asset.url());
        return asset;
    }
}
