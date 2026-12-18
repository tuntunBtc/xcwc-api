package com.yanji;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class TravelSouvenirController {
    private final TravelSouvenirService service;
    private final RegistrationService users;
    private final PublicUploadService uploads;

    public TravelSouvenirController(TravelSouvenirService service, RegistrationService users, PublicUploadService uploads) {
        this.service = service;
        this.users = users;
        this.uploads = uploads;
    }

    public record PersistAiPhotoRequest(String imageUrl) {}

    @PostMapping("/bird/v1/me/ai-photos/persist")
    public Map<String, Object> persistAiPhoto(
        @RequestHeader(value = "Authorization", required = false) String auth,
        @RequestBody PersistAiPhotoRequest body
    ) {
        users.userId(auth);
        var uploaded = uploads.persistRemoteAiImage(body == null ? null : body.imageUrl());
        return Map.of(
            "id", uploaded.id(),
            "url", uploaded.url(),
            "mime", uploaded.mime(),
            "width", uploaded.width(),
            "height", uploaded.height(),
            "size", uploaded.size()
        );
    }

    @GetMapping("/admin/v1/bird/souvenirs")
    public Map<String, Object> adminList() {
        return service.adminListSouvenirs();
    }

    @PostMapping("/admin/v1/bird/souvenirs")
    public Map<String, Object> adminCreate(@RequestBody TravelSouvenirService.SouvenirInput body) {
        return service.adminCreateSouvenir(body);
    }

    @PutMapping("/admin/v1/bird/souvenirs/{id}")
    public Map<String, Object> adminUpdate(@PathVariable String id, @RequestBody TravelSouvenirService.SouvenirInput body) {
        return service.adminUpdateSouvenir(id, body);
    }

    @DeleteMapping("/admin/v1/bird/souvenirs/{id}")
    public ResponseEntity<Void> adminDelete(@PathVariable String id) {
        service.adminDeleteSouvenir(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/bird/v1/me/travel/status")
    public Map<String, Object> travelStatus(
        @RequestHeader(value = "Authorization", required = false) String auth,
        @RequestParam(defaultValue = "") String petId,
        @RequestParam(defaultValue = "0") int todaySteps,
        @RequestParam(defaultValue = "true") boolean allowAutoDepart
    ) {
        return service.travelStatus(auth, petId, todaySteps, allowAutoDepart);
    }

    @PostMapping("/bird/v1/me/travel/canned-food")
    public Map<String, Object> sendCannedFood(
        @RequestHeader(value = "Authorization", required = false) String auth,
        @RequestBody TravelSouvenirService.CannedFoodRequest body
    ) {
        return service.sendCannedFood(auth, body);
    }

    @GetMapping("/bird/v1/me/souvenirs")
    public Map<String, Object> listSouvenirs(@RequestHeader(value = "Authorization", required = false) String auth) {
        return service.listUserSouvenirs(auth);
    }

    @PostMapping("/bird/v1/me/souvenirs/{id}/claim")
    public Map<String, Object> claimSouvenir(
        @RequestHeader(value = "Authorization", required = false) String auth,
        @PathVariable String id
    ) {
        return service.claimSouvenir(auth, id);
    }
}
