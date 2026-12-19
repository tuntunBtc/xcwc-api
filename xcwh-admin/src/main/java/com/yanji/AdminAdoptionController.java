package com.yanji;

import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/v1/adoptions")
public class AdminAdoptionController {
    private static final MediaType XLSX_MEDIA_TYPE = MediaType.parseMediaType(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final AdminAdoptionService service;

    public AdminAdoptionController(AdminAdoptionService service) {
        this.service = service;
    }

    public record CreateTaskBody(
            String taskName,
            String characterId,
            int count,
            String batchNo,
            String ipCode,
            Boolean initialActive,
            String remark) {}

    public record UpdateTaskBody(String taskName, String remark) {}

    public record TaskStatusBody(boolean active, Boolean includeAdopted) {}

    public record BirdStatusBody(boolean active) {}

    @GetMapping("/brand-options")
    public Object brandOptions() {
        return service.brandOptions();
    }

    @GetMapping("/users")
    public Object listUsers(
            @RequestParam(defaultValue = "") String userId,
            @RequestParam(defaultValue = "") String source,
            @RequestParam(defaultValue = "") String hasBird,
            @RequestParam(defaultValue = "") String envVersion,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listUsers(userId, source, hasBird, envVersion, page, size);
    }

    @GetMapping("/users/{userId}")
    public Object userDetail(@PathVariable String userId) {
        return service.userDetail(userId);
    }

    @GetMapping("/birds")
    public Object listBirds(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "") String userId,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "") String taskId,
            @RequestParam(defaultValue = "") String characterId,
            @RequestParam(defaultValue = "") String batchNo,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listBirds(query, userId, status, taskId, characterId, batchNo, page, size);
    }

    @GetMapping("/birds/{codeOrId}")
    public Object birdDetail(@PathVariable String codeOrId) {
        return service.birdDetail(codeOrId);
    }

    @PostMapping("/birds/{codeOrId}/status")
    public Object setBirdStatus(@PathVariable String codeOrId, @RequestBody BirdStatusBody body) {
        return service.setBirdStatus(codeOrId, body.active());
    }

    @GetMapping("/tasks")
    public Object listTasks(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "") String characterId,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listTasks(query, characterId, status, page, size);
    }

    @GetMapping("/tasks/{taskId}")
    public Object taskDetail(@PathVariable String taskId) {
        return service.taskDetail(taskId);
    }

    @PostMapping("/tasks")
    public Object createTask(@RequestBody CreateTaskBody body) {
        return service.createTask(
            body.taskName(),
            body.characterId(),
            body.count(),
            body.batchNo(),
            body.ipCode(),
            body.initialActive(),
            body.remark());
    }

    @PutMapping("/tasks/{taskId}")
    public Object updateTask(@PathVariable String taskId, @RequestBody UpdateTaskBody body) {
        return service.updateTask(taskId, body.taskName(), body.remark());
    }

    @PostMapping("/tasks/{taskId}/status")
    public Object setTaskStatus(@PathVariable String taskId, @RequestBody TaskStatusBody body) {
        return service.setTaskStatus(taskId, body.active(), Boolean.TRUE.equals(body.includeAdopted()));
    }

    @GetMapping("/tasks/{taskId}/export")
    public ResponseEntity<byte[]> exportTask(
            @PathVariable String taskId,
            @RequestParam(defaultValue = "ALL") String scope) {
        var file = service.exportTaskXlsx(taskId, scope);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(XLSX_MEDIA_TYPE);
        headers.setContentDisposition(
            ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build());
        headers.setCacheControl("no-store");
        return ResponseEntity.ok().headers(headers).body(file.content());
    }
}
