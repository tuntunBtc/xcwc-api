package com.yanji;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Generates short-lived WeChat Mini Program URL Schemes on demand for NFC domain relay
 * (https://bird.xinchengip.com/register.html?birdCode=...).
 */
@Service
public class NfcLaunchService {
    private static final Set<String> ALLOWED_ENVS = Set.of("release", "trial", "develop");
    private static final URI STABLE_TOKEN_URI = URI.create("https://api.weixin.qq.com/cgi-bin/stable_token");

    private final WxRunProperties wx;
    private final RegistrationService registration;
    private final ObjectMapper mapper;
    private final HttpClient http;

    private String cachedToken;
    private Instant tokenExpiresAt = Instant.EPOCH;

    public NfcLaunchService(WxRunProperties wx, RegistrationService registration, ObjectMapper mapper) {
        this.wx = wx;
        this.registration = registration;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
    }

    public Map<String, Object> resolveLaunch(String rawBirdCode, String rawEnv) {
        String birdCode = rawBirdCode == null ? "" : rawBirdCode.strip();
        String env = (rawEnv != null && ALLOWED_ENVS.contains(rawEnv.strip().toLowerCase()))
            ? rawEnv.strip().toLowerCase()
            : "release";

        var out = new LinkedHashMap<String, Object>();
        out.put("birdCode", birdCode);
        out.put("envVersion", env);

        Map<String, Object> birdInfo = null;
        if (!birdCode.isEmpty()) {
            try {
                var bird = registration.findByCode(birdCode);
                birdInfo = new LinkedHashMap<>();
                birdInfo.put("id", bird.id());
                birdInfo.put("birdCode", bird.birdCode());
                birdInfo.put("name", bird.name());
                birdInfo.put("cityName", bird.cityName());
                birdInfo.put("typeName", bird.typeName());
                birdInfo.put("claimed", bird.claimed());
                birdInfo.put("active", bird.active());
            } catch (Exception e) {
                out.put("birdError", e.getMessage());
            }
        }
        out.put("bird", birdInfo);

        if (wx.appId == null || wx.appId.isBlank() || wx.secret == null || wx.secret.isBlank()) {
            out.put("schemeUrl", null);
            out.put("error", "WX_APP_UNCONFIGURED");
            return out;
        }

        try {
            String token = accessToken();
            String path = birdCode.isEmpty() ? "/pages/index/index" : "/pages/adopt/adopt";
            String query = birdCode.isEmpty() ? "" : ("code=" + URLEncoder.encode(birdCode, StandardCharsets.UTF_8));

            var jumpWxa = new LinkedHashMap<String, Object>();
            jumpWxa.put("path", path);
            if (!query.isEmpty()) jumpWxa.put("query", query);
            jumpWxa.put("env_version", env);

            var payload = new LinkedHashMap<String, Object>();
            payload.put("jump_wxa", jumpWxa);
            payload.put("is_expire", true);
            payload.put("expire_type", 1);
            payload.put("expire_interval", 1);

            URI uri = URI.create("https://api.weixin.qq.com/wxa/generatescheme?access_token="
                + URLEncoder.encode(token, StandardCharsets.UTF_8));
            HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode json = mapper.readTree(resp.body());
            int errcode = json.path("errcode").asInt(-1);
            if (errcode == 0 && json.hasNonNull("openlink")) {
                out.put("schemeUrl", json.get("openlink").asText());
                out.put("error", null);
            } else {
                // If token was invalidated remotely, clear cache so next call refreshes
                if (errcode == 40001 || errcode == 42001) invalidateToken();
                out.put("schemeUrl", null);
                out.put("error", "WX_SCHEME_" + errcode + ": " + json.path("errmsg").asText("unknown"));
            }
        } catch (Exception e) {
            out.put("schemeUrl", null);
            out.put("error", "WX_SCHEME_FAILED");
        }
        return out;
    }

    private synchronized void invalidateToken() {
        cachedToken = null;
        tokenExpiresAt = Instant.EPOCH;
    }

    private synchronized String accessToken() throws Exception {
        if (cachedToken != null && Instant.now().isBefore(tokenExpiresAt)) {
            return cachedToken;
        }
        var body = Map.of(
            "grant_type", "client_credential",
            "appid", wx.appId,
            "secret", wx.secret,
            "force_refresh", false
        );
        HttpRequest req = HttpRequest.newBuilder(STABLE_TOKEN_URI)
            .timeout(Duration.ofSeconds(8))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body), StandardCharsets.UTF_8))
            .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode json = mapper.readTree(resp.body());
        String token = json.path("access_token").asText("");
        if (token.isEmpty()) {
            throw new IllegalStateException("Failed to fetch WeChat access_token: " + json.path("errcode").asInt(-1));
        }
        long ttl = Math.max(120L, json.path("expires_in").asLong(7200L) - 300L);
        cachedToken = token;
        tokenExpiresAt = Instant.now().plusSeconds(ttl);
        return cachedToken;
    }
}
