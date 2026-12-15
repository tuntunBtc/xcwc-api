package com.yanji;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/v1/adoptions")
public class AdminAdoptionController {
    private final AdminAdoptionService service;

    public AdminAdoptionController(AdminAdoptionService service) {
        this.service = service;
    }

    @GetMapping("/users")
    public Object listUsers(
            @RequestParam(defaultValue = "") String userId,
            @RequestParam(defaultValue = "") String source,
            @RequestParam(defaultValue = "") String hasBird,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listUsers(userId, source, hasBird, page, size);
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
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.listBirds(query, userId, status, page, size);
    }

    @GetMapping("/birds/{codeOrId}")
    public Object birdDetail(@PathVariable String codeOrId) {
        return service.birdDetail(codeOrId);
    }
}
