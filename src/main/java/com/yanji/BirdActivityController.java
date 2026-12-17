package com.yanji;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class BirdActivityController {
    private final BirdActivityService service;

    public BirdActivityController(BirdActivityService service) {
        this.service = service;
    }

    public record ToggleBody(boolean published) {}

    @GetMapping("/bird/v1/activities")
    public Map<String, Object> publicList() {
        return service.publicList();
    }

    @GetMapping("/bird/v1/activities/{id}")
    public Map<String, Object> publicDetail(@PathVariable String id) {
        return service.publicDetail(id);
    }

    @GetMapping("/admin/v1/bird/activities")
    public Map<String, Object> adminList() {
        return service.adminList();
    }

    @PostMapping("/admin/v1/bird/activities")
    public Map<String, Object> create(@RequestBody BirdActivityService.ActivityInput body) {
        return service.create(body);
    }

    @PutMapping("/admin/v1/bird/activities/{id}")
    public Map<String, Object> update(@PathVariable String id, @RequestBody BirdActivityService.ActivityInput body) {
        return service.update(id, body);
    }

    @PostMapping("/admin/v1/bird/activities/{id}/toggle")
    public Map<String, Object> toggle(@PathVariable String id, @RequestBody ToggleBody body) {
        return service.toggle(id, body.published());
    }

    @DeleteMapping("/admin/v1/bird/activities/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
