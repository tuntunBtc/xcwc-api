package com.yanji;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class ManagedImageController {
    private static final int MAX_THUMB_CACHE = 128;
    private final ManagedImageService service;
    private final Map<String, ContentController.CachedThumb> thumbCache = new ConcurrentHashMap<>();

    public ManagedImageController(ManagedImageService service) {
        this.service = service;
    }

    @GetMapping("/admin/v1/bird/images")
    public Map<String, Object> adminList(
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int pageSize,
        @RequestParam(defaultValue = "") String query,
        @RequestParam(defaultValue = "") String category
    ) {
        return service.adminList(page, pageSize, query, category);
    }

    @PostMapping("/admin/v1/bird/images")
    public Map<String, Object> adminCreate(@RequestBody ManagedImageService.ImageInput body) {
        return service.adminCreate(body);
    }

    @PutMapping("/admin/v1/bird/images/{id}")
    public Map<String, Object> adminUpdate(@PathVariable String id, @RequestBody ManagedImageService.ImageInput body) {
        return service.adminUpdate(id, body);
    }

    @DeleteMapping("/admin/v1/bird/images/{id}")
    public ResponseEntity<Void> adminDelete(@PathVariable String id) {
        service.adminDelete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/bird/v1/images/{key}")
    public ResponseEntity<byte[]> publicImage(
        @PathVariable String key,
        @RequestParam(value = "w", required = false) Integer w
    ) {
        ManagedImageService.PublicImage img = service.resolvePublicImage(key);
        String mime = img.mime();
        byte[] bytes = service.readManagedBytes(img.assetId());
        if (w != null && mime != null && mime.startsWith("image/") && !mime.contains("gif")) {
            int target = Math.max(64, Math.min(1080, w));
            String cacheKey = img.assetId() + ":" + target;
            ContentController.CachedThumb cached = thumbCache.get(cacheKey);
            if (cached == null) {
                cached = ContentController.buildThumbnail(bytes, mime, target);
                if (thumbCache.size() >= MAX_THUMB_CACHE) thumbCache.clear();
                thumbCache.put(cacheKey, cached);
            }
            bytes = cached.bytes();
            mime = cached.mime();
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(mime))
            .header("Cache-Control", "public, max-age=300")
            .body(bytes);
    }
}
