package com.yanji;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppRuntimeConfigService {
    private static final String KEY_SHOP_ENABLED = "shop_enabled";
    private static final String KEY_WEIDIAN_APP_ID = "weidian_app_id";
    private static final String KEY_WEIDIAN_PATH = "weidian_path";

    public record AppConfig(boolean shopEnabled, String weidianAppId, String weidianPath) {}
    public record UpdateRequest(Boolean shopEnabled, String weidianAppId, String weidianPath) {}

    private final JdbcTemplate db;
    private final AdminAccess access;

    public AppRuntimeConfigService(JdbcTemplate db, AdminAccess access) {
        this.db = db;
        this.access = access;
    }

    public AppConfig readPublic() {
        var rows = db.queryForList("SELECT config_key, config_value FROM app_runtime_config");
        Map<String, String> values = new LinkedHashMap<>();
        for (var row : rows) {
            values.put(String.valueOf(row.get("config_key")), row.get("config_value") == null ? "" : String.valueOf(row.get("config_value")));
        }
        boolean shopEnabled = "true".equalsIgnoreCase(values.getOrDefault(KEY_SHOP_ENABLED, "false").strip());
        String weidianAppId = values.getOrDefault(KEY_WEIDIAN_APP_ID, "").strip();
        String weidianPath = values.getOrDefault(KEY_WEIDIAN_PATH, "").strip();
        return new AppConfig(shopEnabled, weidianAppId, weidianPath);
    }

    public AppConfig readAdmin() {
        access.require("content:read");
        return readPublic();
    }

    @Transactional
    public AppConfig update(UpdateRequest input) {
        var actor = access.require("content:edit");
        if (input == null) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_INPUT", "配置参数不能为空");
        }
        AppConfig current = readPublic();
        boolean nextShop = input.shopEnabled() != null ? input.shopEnabled() : current.shopEnabled();
        String nextAppId = input.weidianAppId() != null ? input.weidianAppId().strip() : current.weidianAppId();
        String nextPath = input.weidianPath() != null ? input.weidianPath().strip() : current.weidianPath();
        if (!nextAppId.isEmpty() && !nextAppId.matches("wx[0-9a-fA-F]{16}")) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_WEIDIAN_APP_ID", "微店小程序 AppID 格式不正确");
        }
        if (nextPath.length() > 256 || nextPath.codePoints().anyMatch(Character::isISOControl)) {
            throw new RegistrationService.Failure(HttpStatus.BAD_REQUEST, "INVALID_WEIDIAN_PATH", "微店页面路径格式不正确");
        }
        Timestamp now = Timestamp.from(Instant.now());
        upsert(KEY_SHOP_ENABLED, Boolean.toString(nextShop), now);
        upsert(KEY_WEIDIAN_APP_ID, nextAppId, now);
        upsert(KEY_WEIDIAN_PATH, nextPath, now);
        db.update(
            "INSERT INTO sys_oper_log(title,business_type,oper_name,oper_param,status,oper_time) VALUES(?,2,?,?,0,CURRENT_TIMESTAMP)",
            "UPDATE_APP_CONFIG",
            actor.username(),
            "shopEnabled=" + nextShop + ",weidianConfigured=" + !nextAppId.isEmpty()
        );
        return new AppConfig(nextShop, nextAppId, nextPath);
    }

    private void upsert(String key, String value, Timestamp now) {
        int updated = db.update("UPDATE app_runtime_config SET config_value=?, updated_at=? WHERE config_key=?", value, now, key);
        if (updated == 0) {
            db.update("INSERT INTO app_runtime_config(config_key, config_value, updated_at) VALUES(?,?,?)", key, value, now);
        }
    }
}
