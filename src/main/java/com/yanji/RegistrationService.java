package com.yanji;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(12);
    private final String dummyHash = passwords.encode("not-a-user-password");

    private final org.springframework.beans.factory.ObjectProvider<PointsService> points;
    private final DiaryCompanionEnrollment companions;
    public RegistrationService(JdbcTemplate jdbc, org.springframework.beans.factory.ObjectProvider<PointsService> points,
                               DiaryCompanionEnrollment companions) {
        this.jdbc = jdbc;
        this.points = points;
        this.companions = companions;
    }

    public record Session(String token, String username, Instant expiresAt) {}
    public record Bird(String id, String typeId, String name, boolean claimed, Instant claimedAt, String image, String cityCode, String cityName, String typeName, String skinId, String skinName, String batchNo, String birdCode, String ipCode, String codeCity, String imagePath, boolean active) {}
    public record Provisioned(String id, String claimCode) {}
    private record BirdRow(String id, String typeId, String name, String claimHash, String ownerId, Timestamp claimedAt, String cityCode, String cityName, String typeName, String skinId, String skinName, String batchNo, String birdCode, String ipCode, String codeCity, String imagePath, boolean active) {}

    public static class Failure extends RuntimeException {
        final HttpStatus status;
        final String code;
        Failure(HttpStatus status, String code, String message) {
            super(message); this.status = status; this.code = code;
        }
    }

    private Failure failure(HttpStatus status, String code, String message) { return new Failure(status, code, message); }

    String randomKey(int bytes) {
        byte[] buffer = new byte[bytes]; random.nextBytes(buffer);
        return HexFormat.of().formatHex(buffer);
    }

    static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }

    private void checkPassword(String password) {
        if (password == null || password.length() < 10 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw failure(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "密码至少 10 个字符，UTF-8 编码不能超过 72 字节");
        }
    }

    @Transactional
    public Session register(String username, String password) {
        checkPassword(password);
        String id = randomKey(16);
        try { jdbc.update("INSERT INTO app_user(id,username,password_hash,created_at) VALUES(?,?,?,?)", id, username, passwords.encode(password), Timestamp.from(Instant.now())); }
        catch (DuplicateKeyException exception) { throw failure(HttpStatus.CONFLICT, "USERNAME_TAKEN", "该账号已存在，请登录或更换账号"); }
        return issueSession(id, username);
    }

    @Transactional
    public Session login(String username, String password) {
        checkPassword(password);
        var users = jdbc.queryForList("SELECT id,password_hash FROM app_user WHERE username=? AND wx_openid IS NULL", username);
        String hash = users.isEmpty() ? dummyHash : (String) users.getFirst().get("password_hash");
        boolean matches = passwords.matches(password, hash);
        if (users.isEmpty() || !matches) throw failure(HttpStatus.UNAUTHORIZED, "INVALID_LOGIN", "账号或密码不正确");
        return issueSession((String) users.getFirst().get("id"), username);
    }

    private Session issueSession(String id, String username) {
        jdbc.update("DELETE FROM auth_session WHERE expires_at < ?", Timestamp.from(Instant.now()));
        String token = randomKey(32);
        // Match the persisted TIMESTAMP precision so login and session reads agree.
        Instant expires = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        jdbc.update("INSERT INTO auth_session(token_hash,user_id,expires_at) VALUES(?,?,?)", digest(token), id, Timestamp.from(expires));
        return new Session(token, username, expires);
    }

    @org.springframework.beans.factory.annotation.Value("${app.wx.app-id:}")
    private String wxAppId;
    @org.springframework.beans.factory.annotation.Value("${app.wx.legacy-app-id:}")
    private String legacyAppId;

    public String ensureUserByOpenid(String openid) {
        return ensureWechatUser(wxAppId, openid);
    }

    String ensureWechatUser(String appId, String openid) {
        if (appId == null || !appId.matches("[A-Za-z0-9_-]{1,64}") || openid == null || openid.isBlank()
                || openid.codePointCount(0, openid.length()) > 64
                || !StandardCharsets.UTF_8.newEncoder().canEncode(openid)) {
            throw failure(HttpStatus.UNAUTHORIZED, "WX_LOGIN_FAILED", "Invalid WeChat identity");
        }
        byte[] app = appId.getBytes(StandardCharsets.UTF_8);
        byte[] identity = openid.getBytes(StandardCharsets.UTF_8);
        var rows = jdbc.queryForList("SELECT id FROM app_user WHERE wx_appid=? AND wx_openid=?", app, identity);
        if (!rows.isEmpty()) return (String) rows.getFirst().get("id");
        var legacy = jdbc.queryForList("SELECT id FROM app_user WHERE wx_appid IS NULL AND wx_openid=? FOR UPDATE", identity);
        if (!legacy.isEmpty()) {
            if (!appId.equals(legacyAppId) || legacy.size() != 1)
                throw failure(HttpStatus.SERVICE_UNAVAILABLE, "WX_IDENTITY_MIGRATION_REQUIRED", "Legacy WeChat AppID must be verified");
            String id = (String) legacy.getFirst().get("id");
            jdbc.update("UPDATE app_user SET wx_appid=? WHERE id=? AND wx_appid IS NULL", app, id);
            return id;
        }
        String id = randomKey(16);
        String username = "wx_" + digest(appId + ":" + openid).substring(0, 29);
        try {
            jdbc.update("INSERT INTO app_user(id,username,password_hash,wx_appid,wx_openid,created_at) VALUES(?,?,?,?,?,?)",
                id, username, dummyHash, app, identity, Timestamp.from(Instant.now()));
        } catch (DuplicateKeyException error) {
            rows = jdbc.queryForList("SELECT id FROM app_user WHERE wx_appid=? AND wx_openid=?", app, identity);
            if (!rows.isEmpty()) return (String) rows.getFirst().get("id");
            throw error;
        }
        return id;
    }

    /** 记录小程序客户端上报的运行版本（develop / trial / release），仅用于运营排查，不用于鉴权。 */
    public void recordEnvVersion(String userId, String envVersion) {
        if (userId == null || envVersion == null) return;
        String normalized = envVersion.strip().toLowerCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("develop", "trial", "release").contains(normalized)) return;
        jdbc.update("UPDATE app_user SET last_env_version=? WHERE id=?", normalized, userId);
    }

    /** 为已存在的用户下发登录令牌（微信登录复用账号体系）。 */
    public Session issueSessionForUser(String userId) {
        String username = jdbc.queryForObject("SELECT username FROM app_user WHERE id=?", String.class, userId);
        return issueSession(userId, username);
    }

    String userId(String authorization) {
        if (authorization == null || !authorization.matches("Bearer [0-9a-f]{64}")) throw failure(HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED", "请先登录");
        var users = jdbc.queryForList("SELECT user_id FROM auth_session WHERE token_hash=? AND expires_at>?", digest(authorization.substring(7)), Timestamp.from(Instant.now()));
        if (users.isEmpty()) throw failure(HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED", "登录已失效，请重新登录");
        return (String) users.getFirst().get("user_id");
    }

    public void logout(String authorization) {
        userId(authorization);
        jdbc.update("DELETE FROM auth_session WHERE token_hash=?", digest(authorization.substring(7)));
    }

    private BirdRow row(java.sql.ResultSet result, int rowNumber) throws java.sql.SQLException {
        return new BirdRow(result.getString("id"), result.getString("type_id"), result.getString("name"), result.getString("claim_hash"), result.getString("owner_id"), result.getTimestamp("claimed_at"), result.getString("city_code"), result.getString("city_name"), result.getString("type_name"), result.getString("skin_id"), result.getString("skin_name"), result.getString("batch_no"), result.getString("bird_code"), result.getString("ip_code"), result.getString("code_city"), result.getString("image_path"), result.getBoolean("active"));
    }

    private Bird view(BirdRow bird) {
        return new Bird(bird.id(), bird.typeId(), bird.name(), bird.ownerId() != null, bird.claimedAt() == null ? null : bird.claimedAt().toInstant(), bird.imagePath(), bird.cityCode(), bird.cityName(), bird.typeName(), bird.skinId(), bird.skinName(), bird.batchNo(), bird.birdCode(), bird.ipCode(), bird.codeCity(), bird.imagePath(), bird.active());
    }

    public Bird find(String id) {
        var birds = jdbc.query("SELECT * FROM bird WHERE id=?", this::row, id);
        if (birds.isEmpty()) throw failure(HttpStatus.NOT_FOUND, "BIRD_NOT_FOUND", "没有找到这只小鸟，请检查链接");
        return publicBird(birds.getFirst());
    }

    private boolean hasActiveOwner(String birdId) {
        return !jdbc.queryForList("SELECT id FROM bird_binding WHERE active_bird_id=?", String.class, birdId).isEmpty();
    }

    private Bird publicBird(BirdRow bird) {
        requireActive(bird);
        return new Bird(bird.id(), bird.typeId(), bird.birdCode() == null ? "燕叽" : bird.typeName(), hasActiveOwner(bird.id()), null, bird.imagePath(), bird.cityCode(), bird.cityName(), bird.typeName(), bird.skinId(), bird.skinName(), bird.batchNo(), bird.birdCode(), bird.ipCode(), bird.codeCity(), bird.imagePath(), bird.active());
    }

    private void requireActive(BirdRow bird) {
        if (!bird.active()) throw failure(HttpStatus.GONE, "BIRD_INACTIVE", "这只实体小鸟已停用，请联系工作人员");
    }

    public Bird findByCode(String code) {
        BirdCodes.validate(code);
        var birds = jdbc.query("SELECT * FROM bird WHERE bird_code=?", this::row, code);
        if (birds.isEmpty()) throw failure(HttpStatus.NOT_FOUND, "BIRD_NOT_FOUND", "没有找到这只小鸟，请检查完整编码");
        return publicBird(birds.getFirst());
    }

    private Bird bindingBird(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        BirdRow b=row(r,n);
        return new Bird(b.id(),b.typeId(),r.getString("binding_name"),true,r.getTimestamp("binding_at").toInstant(),b.imagePath(),
            b.cityCode(),b.cityName(),b.typeName(),b.skinId(),b.skinName(),b.batchNo(),b.birdCode(),b.ipCode(),b.codeCity(),b.imagePath(),b.active());
    }
    public List<Bird> mine(String authorization) {
        return jdbc.query("SELECT b.*,bb.nickname AS binding_name,bb.created_at AS binding_at FROM bird_binding bb JOIN bird b ON b.id=bb.bird_id WHERE bb.user_id=? AND bb.released_at IS NULL ORDER BY bb.created_at DESC,b.id",this::bindingBird,userId(authorization));
    }
    public record Binding(String birdId, boolean bound, String bindingId, String nickname, String eggId, String eggStatus, Instant hatchedAt, boolean adoptedByOther, String ownershipId) {
        public Binding(String birdId, boolean bound, String bindingId, String nickname, String eggId, String eggStatus, Instant hatchedAt) {
            this(birdId, bound, bindingId, nickname, eggId, eggStatus, hatchedAt, false, null);
        }
    }
    public record ReleaseResult(String bindingId, String birdId, boolean released, Instant releasedAt, boolean replayed) {}
    public Binding binding(String auth,String birdId) { return bindingFor(userId(auth),birdId); }
    private Binding bindingFor(String user,String birdId) {
        var rows=jdbc.query("SELECT bb.*,h.id AS ownership_id FROM bird_binding bb JOIN bird_binding_history h ON h.binding_id=bb.id AND h.released_at IS NULL WHERE bb.user_id=? AND bb.bird_id=? AND bb.released_at IS NULL FOR UPDATE",(r,n)->
            new Binding(birdId,true,r.getString("id"),r.getString("nickname"),r.getString("id"),"HATCHED",r.getTimestamp("hatched_at").toInstant(),false,r.getString("ownership_id")),user,birdId);
        if (!rows.isEmpty()) return rows.getFirst();
        boolean takenByOther = !jdbc.queryForList("SELECT id FROM bird_binding WHERE active_bird_id=?", String.class, birdId).isEmpty();
        return new Binding(birdId,false,null,null,null,null,null,takenByOther,null);
    }
    public record CurrentSession(String userId,String username,Instant expiresAt) {}
    public CurrentSession session(String auth) {
        String user=userId(auth);
        return jdbc.queryForObject("SELECT u.username,s.expires_at FROM auth_session s JOIN app_user u ON u.id=s.user_id WHERE s.token_hash=?",
            (r,n)->new CurrentSession(user,r.getString(1),r.getTimestamp(2).toInstant()),digest(auth.substring(7)));
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Binding adopt(String auth,String birdId,String requestId,String name) {
        String user=userId(auth);
        jdbc.queryForObject("SELECT id FROM app_user WHERE id=? FOR UPDATE",String.class,user);
        if(requestId==null||!requestId.matches("[A-Za-z0-9_-]{16,64}"))throw failure(HttpStatus.BAD_REQUEST,"INVALID_REQUEST_ID","请提供有效请求编号");
        if(name==null)throw failure(HttpStatus.BAD_REQUEST,"INVALID_NAME","请输入 1～6 个字的昵称");
        String nickname=name.strip();int length=nickname.codePointCount(0,nickname.length());
        if(length<1||length>6||nickname.codePoints().anyMatch(Character::isISOControl))throw failure(HttpStatus.BAD_REQUEST,"INVALID_NAME","请输入 1～6 个字的昵称");
        var priorHist=jdbc.queryForList("SELECT id,binding_id,bird_id,nickname,adopted_at,released_at FROM bird_binding_history WHERE user_id=? AND adopt_request_id=?",user,requestId);
        if(!priorHist.isEmpty()){
            var row=priorHist.getFirst();
            if(!birdId.equals(row.get("bird_id"))||!nickname.equals(row.get("nickname")))
                throw failure(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一请求编号不能用于不同领养内容");
            String existingId=(String)row.get("binding_id");
            Instant adopted=((Timestamp)row.get("adopted_at")).toInstant();
            boolean active=row.get("released_at")==null;
            return new Binding(birdId,active,existingId,(String)row.get("nickname"),existingId,"HATCHED",adopted,false,(String)row.get("id"));
        }
        var birds=jdbc.query("SELECT * FROM bird WHERE id=? FOR UPDATE",this::row,birdId);
        if(birds.isEmpty())throw failure(HttpStatus.NOT_FOUND,"BIRD_NOT_FOUND","没有找到这只小鸟");
        requireActive(birds.getFirst());
        var activeOwners=jdbc.queryForList("SELECT id,user_id FROM bird_binding WHERE active_bird_id=? FOR UPDATE",birdId);
        if(!activeOwners.isEmpty()){
            String ownerId=(String)activeOwners.getFirst().get("user_id");
            if(user.equals(ownerId))return bindingFor(user,birdId);
            throw failure(HttpStatus.CONFLICT,"BIRD_ALREADY_ADOPTED","这只小鸟已经有主人啦");
        }
        var publications=jdbc.queryForList("SELECT r.payload FROM content_workspace w JOIN content_release r ON r.id=w.published_id WHERE w.id=1",String.class);
        var roles=jdbc.queryForList("SELECT character_id FROM content_entity WHERE bird_id=?",String.class,birdId);
        if(!roles.isEmpty()&&!publications.isEmpty()){
            try{var config=new com.fasterxml.jackson.databind.ObjectMapper().readTree(publications.getFirst());boolean enabled=false;for(var role:config.path("characters"))if(role.path("id").asText().equals(roles.getFirst()))enabled=role.path("adoptionEnabled").asBoolean();
                if(!enabled)throw failure(HttpStatus.CONFLICT,"CHARACTER_ADOPTION_CLOSED","该角色暂不开放新领养");
            }catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
        }
        Instant now=Instant.now();
        String diaryCharacter = !roles.isEmpty() && DiaryBooks.id(roles.getFirst()) ? roles.getFirst() : null;
        var priorOwned = jdbc.queryForList(
            "SELECT id, diary_character_id FROM bird_binding WHERE user_id=? AND bird_id=? AND released_at IS NOT NULL ORDER BY released_at DESC, created_at DESC LIMIT 1 FOR UPDATE",
            user, birdId);
        String id;
        boolean restored = false;
        if (!priorOwned.isEmpty()) {
            id = (String) priorOwned.getFirst().get("id");
            restored = true;
            try {
                int updated = jdbc.update(
                    "UPDATE bird_binding SET active_bird_id=?,released_at=NULL,release_request_id=NULL,request_id=?,nickname=?,adoption_name=?,diary_character_id=COALESCE(diary_character_id,?) WHERE id=? AND user_id=? AND released_at IS NOT NULL",
                    birdId, requestId, nickname, nickname, diaryCharacter, id, user);
                if (updated != 1) throw failure(HttpStatus.CONFLICT, "BIRD_ALREADY_ADOPTED", "这只小鸟已经有主人啦");
            } catch (org.springframework.dao.DataIntegrityViolationException e) {
                throw failure(HttpStatus.CONFLICT, "BIRD_ALREADY_ADOPTED", "这只小鸟已经有主人啦");
            }
            jdbc.update("UPDATE app_user SET state_version=state_version+1 WHERE id=?", user);
        } else {
            id = randomKey(16);
            try {
                jdbc.update("INSERT INTO bird_binding(id,user_id,bird_id,active_bird_id,nickname,adoption_name,request_id,created_at,hatched_at,diary_character_id) VALUES(?,?,?,?,?,?,?,?,?,?)",
                    id,user,birdId,birdId,nickname,nickname,requestId,Timestamp.from(now),Timestamp.from(now),diaryCharacter);
            } catch (org.springframework.dao.DataIntegrityViolationException e) {
                throw failure(HttpStatus.CONFLICT,"BIRD_ALREADY_ADOPTED","这只小鸟已经有主人啦");
            }
        }
        jdbc.update("INSERT INTO bird_binding_history(id,binding_id,user_id,bird_id,nickname,adopted_at,released_at,adopt_request_id,release_request_id,restored) VALUES(?,?,?,?,?,?,NULL,?,NULL,?)",
            randomKey(16), id, user, birdId, nickname, Timestamp.from(now), requestId, restored);
        if (diaryCharacter != null) companions.adopted(user, diaryCharacter, id);
        if(!jdbc.queryForObject("SELECT initial_reward_received FROM app_user WHERE id=? FOR UPDATE",Boolean.class,user)) {
            points.getObject().welcome(user,id);
            jdbc.update("UPDATE app_user SET initial_reward_received=TRUE WHERE id=?",user);
        }
        return bindingFor(user,birdId);
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public ReleaseResult release(String auth, String bindingId, String requestId, String ownershipId) {
        String user = userId(auth);
        jdbc.queryForObject("SELECT id FROM app_user WHERE id=? FOR UPDATE", String.class, user);
        if (bindingId == null || !bindingId.matches("[0-9a-f]{32}")) throw failure(HttpStatus.BAD_REQUEST, "INVALID_PET_ID", "无效的宠物编号");
        if (requestId == null || !requestId.matches("[A-Za-z0-9_-]{16,64}")) throw failure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_ID", "请提供有效请求编号");
        if (ownershipId == null || !ownershipId.matches("[0-9a-f]{32}")) throw failure(HttpStatus.BAD_REQUEST, "INVALID_OWNERSHIP_ID", "请刷新后重新确认领养关系");
        var priorHistory = jdbc.queryForList("SELECT id,binding_id,bird_id,released_at FROM bird_binding_history WHERE user_id=? AND release_request_id=?", user, requestId);
        if (!priorHistory.isEmpty()) {
            var row = priorHistory.getFirst();
            if (!bindingId.equals(row.get("binding_id")) || !ownershipId.equals(row.get("id"))) throw failure(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "同一请求编号不能用于不同放弃操作");
            return new ReleaseResult(bindingId, (String) row.get("bird_id"), true, ((Timestamp) row.get("released_at")).toInstant(), true);
        }
        var rows = jdbc.queryForList("SELECT id,bird_id,released_at FROM bird_binding WHERE id=? AND user_id=? FOR UPDATE", bindingId, user);
        if (rows.isEmpty()) throw failure(HttpStatus.NOT_FOUND, "PET_NOT_FOUND", "没有找到属于你的小鸟");
        var row = rows.getFirst();
        if (row.get("released_at") != null) throw failure(HttpStatus.CONFLICT, "BINDING_ALREADY_RELEASED", "这只小鸟已经放弃领养了");
        Instant now = Instant.now();
        // 绑定可复用，每次领养的历史编号不可复用。先核对并关闭本次领养，再释放实体。
        int closed = jdbc.update("UPDATE bird_binding_history SET released_at=?,release_request_id=? WHERE id=? AND binding_id=? AND user_id=? AND released_at IS NULL",
            Timestamp.from(now), requestId, ownershipId, bindingId, user);
        if (closed != 1) throw failure(HttpStatus.CONFLICT, "OWNERSHIP_CHANGED", "领养关系已变化，请刷新后重新确认");
        jdbc.update("UPDATE bird_binding SET released_at=?,release_request_id=?,active_bird_id=NULL WHERE id=? AND user_id=? AND released_at IS NULL",
            Timestamp.from(now), requestId, bindingId, user);

        jdbc.update("UPDATE app_user SET state_version=state_version+1 WHERE id=?", user);
        return new ReleaseResult(bindingId, (String) row.get("bird_id"), true, now, false);
    }
    /** Compatibility adapter. Hidden codes are no longer required or used. */
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Bird claim(String auth,String id,String ignoredCode,String name) {
        adopt(auth,id,"legacy_"+randomKey(12),name);
        return jdbc.queryForObject("SELECT b.*,bb.nickname AS binding_name,bb.created_at AS binding_at FROM bird_binding bb JOIN bird b ON b.id=bb.bird_id WHERE bb.user_id=? AND bb.bird_id=? AND bb.released_at IS NULL FOR UPDATE",this::bindingBird,userId(auth),id);
    }

    @Transactional
    public void seedDemo() {
        String[][] samples = {
            {"00000000000000000000000000000001", "11111111111111111111111111111111", "hangzhou", "杭州", "demo_white", "测试白色皮肤"},
            {"00000000000000000000000000000002", "22222222222222222222222222222222", "hangzhou", "杭州", "demo_blue", "测试蓝色皮肤"},
            {"00000000000000000000000000000003", "33333333333333333333333333333333", "suzhou", "苏州", "demo_green", "测试绿色皮肤"}
        };
        for (String[] sample : samples) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM bird WHERE id=?", Integer.class, sample[0]) != 0) continue;
            jdbc.update("INSERT INTO bird(id,type_id,name,claim_hash,created_at,city_code,city_name,type_name,skin_id,skin_name,batch_no) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                sample[0], "demo_gaotoubaijie", "测试小鸟", digest(sample[1]), Timestamp.from(Instant.now()), sample[2], sample[3], "高透白洁（测试）", sample[4], sample[5], "DEMO-202610");
        }
    }

    public Provisioned provision() {
        String id = randomKey(16);
        String code = randomKey(16);
        jdbc.update("INSERT INTO bird(id,type_id,name,claim_hash,created_at) VALUES(?,?,?,?,?)", id, "yanji_blue", "燕叽", digest(code), Timestamp.from(Instant.now()));
        return new Provisioned(id, code);
    }
}
