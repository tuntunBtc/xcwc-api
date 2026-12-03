package com.yanji;

import java.net.URI;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/v1/bird/shop/products")
class AdminShopController {
    private final AdminShopService service;
    private final ApiLinks links;

    AdminShopController(AdminShopService service, ApiLinks links) {
        this.service = service;
        this.links = links;
    }

    @GetMapping
    AdminShopService.Page list(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String city,
                               @RequestParam(defaultValue = "") String status, @RequestParam(defaultValue = "") String brandIpId,
                               @RequestParam(defaultValue = "") String ipCode, @RequestParam(defaultValue = "1") int page,
                               @RequestParam(defaultValue = "20") int pageSize) {
        return service.list(q, city, status, brandIpId, ipCode, page, pageSize);
    }

    @GetMapping("/{id}")
    AdminShopService.Item detail(@PathVariable String id) { return service.detail(id); }

    @PostMapping
    ResponseEntity<AdminShopService.Item> create(@RequestBody AdminShopService.Write command) {
        var item = service.create(command);
        return ResponseEntity.created(URI.create(links.birdAdmin()+"/shop/products/"+item.id())).body(item);
    }

    @PutMapping("/{id}")
    AdminShopService.Item update(@PathVariable String id, @RequestBody AdminShopService.Write command) {
        return service.update(id, command);
    }

    @PutMapping("/{id}/status")
    AdminShopService.Item status(@PathVariable String id, @RequestBody AdminShopService.Status command) {
        return service.status(id, command);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable String id, @RequestParam long expectedVersion) {
        service.delete(id, expectedVersion);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ShopCatalogService.ShopFailure.class)
    ResponseEntity<Map<String, String>> failure(ShopCatalogService.ShopFailure error) {
        return ResponseEntity.status(error.status).body(Map.of("code", error.code, "message",error.getMessage()));
    }
}
