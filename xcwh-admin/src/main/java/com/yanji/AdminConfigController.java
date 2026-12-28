package com.yanji;

import java.util.*;
import org.springframework.web.bind.annotation.*;

/** RuoYi-compatible parameter configuration endpoints (/admin/v1/system/config/...). */
@RestController
@RequestMapping("/admin/v1/system/config")
public class AdminConfigController {
    private final AdminConfigService service;

    public AdminConfigController(AdminConfigService service) {
        this.service = service;
    }

    @GetMapping("/list")
    public Object list(
        @RequestParam(required = false) String configName,
        @RequestParam(required = false) String configKey,
        @RequestParam(required = false) String configType,
        @RequestParam(defaultValue = "1") int pageNum,
        @RequestParam(defaultValue = "10") int pageSize
    ) {
        return service.list(configName, configKey, configType, pageNum, pageSize);
    }

    @GetMapping("/{configId}")
    public Object get(@PathVariable long configId) {
        return service.get(configId);
    }

    @GetMapping("/configKey/{configKey}")
    public Object byKey(@PathVariable String configKey) {
        return service.byKey(configKey);
    }

    @PostMapping
    public Object create(@RequestBody Map<String, Object> body) {
        return service.create(body);
    }

    @PutMapping
    public Object update(@RequestBody Map<String, Object> body) {
        return service.update(body);
    }

    @DeleteMapping("/refreshCache")
    public Object refreshCache() {
        return service.refreshCache();
    }

    @DeleteMapping("/{configIds}")
    public Object delete(@PathVariable List<Long> configIds) {
        return service.delete(configIds);
    }
}
