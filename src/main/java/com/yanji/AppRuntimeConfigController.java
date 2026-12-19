package com.yanji;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AppRuntimeConfigController {
    private final AppRuntimeConfigService service;

    public AppRuntimeConfigController(AppRuntimeConfigService service) {
        this.service = service;
    }

    @GetMapping("/bird/v1/config")
    public ResponseEntity<AppRuntimeConfigService.AppConfig> publicConfig() {
        return ResponseEntity.ok()
            .header("Cache-Control", "public, max-age=30, must-revalidate")
            .body(service.readPublic());
    }

    @GetMapping("/admin/v1/bird/app-config")
    public AppRuntimeConfigService.AppConfig adminRead() {
        return service.readAdmin();
    }

    @PutMapping("/admin/v1/bird/app-config")
    public AppRuntimeConfigService.AppConfig adminUpdate(@RequestBody AppRuntimeConfigService.UpdateRequest body) {
        return service.update(body);
    }
}
