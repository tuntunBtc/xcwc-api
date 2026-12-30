package com.yanji;

import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class UserPhotoAlbumController {
    private final UserPhotoAlbumService service;
    private final RegistrationService users;
    private final PublicUploadService uploads;

    public UserPhotoAlbumController(
            UserPhotoAlbumService service,
            RegistrationService users,
            PublicUploadService uploads) {
        this.service = service;
        this.users = users;
        this.uploads = uploads;
    }

    @GetMapping("/bird/v1/me/album")
    public Map<String, Object> list(@RequestHeader(value = "Authorization", required = false) String auth) {
        return service.list(auth);
    }

    @PostMapping("/bird/v1/me/album")
    public Map<String, Object> create(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody UserPhotoAlbumService.CreatePhotoRequest body) {
        return service.create(auth, body);
    }

    @PostMapping(value = "/bird/v1/me/album/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> upload(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestPart("file") MultipartFile file) {
        users.userId(auth);
        var uploaded = uploads.uploadUserPhoto(file);
        return Map.of(
            "id", uploaded.id(),
            "url", uploaded.url(),
            "mime", uploaded.mime(),
            "width", uploaded.width(),
            "height", uploaded.height(),
            "size", uploaded.size()
        );
    }

    @DeleteMapping("/bird/v1/me/album/{id}")
    public ResponseEntity<Void> remove(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable String id) {
        service.remove(auth, id);
        return ResponseEntity.noContent().build();
    }
}
