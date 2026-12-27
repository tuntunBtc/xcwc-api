package com.yanji;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;

@RestController
public class NestInteractionController {
    static final String ADMIN="/admin/v1/bird/brand-ips/{id}/nest-interactions";
    private final NestInteractionService service;
    public NestInteractionController(NestInteractionService service){this.service=service;}
    public record Draft(Long expectedVersion,JsonNode actions){}
    public record Publish(Long expectedVersion){}
    public record Restore(Long expectedVersion,Long historyId){}
    public record BackgroundDraft(Long expectedVersion, java.util.List<String> imageIds) {}
    static final String BACKGROUNDS="/admin/v1/bird/brand-ips/{id}/background-candidates";
    @GetMapping(BACKGROUNDS) public Object backgrounds(@PathVariable String id){return service.adminBackgrounds(id);}
    @PutMapping(BACKGROUNDS) public Object backgrounds(@PathVariable String id,@RequestBody BackgroundDraft draft){return service.saveBackgrounds(id,draft.expectedVersion(),draft.imageIds());}
    @GetMapping("/bird/v1/background-candidates/{id}") public Object previewBackgrounds(@PathVariable String id){return service.previewBackgrounds(id);}
    @GetMapping(ADMIN) public Object draft(@PathVariable String id){return service.compareDraft(id);}
    @PutMapping(ADMIN) public Object save(@PathVariable String id,@RequestBody Draft draft){return service.save(id,draft.expectedVersion(),draft.actions());}
    @PostMapping(ADMIN+"/publish") public Object publish(@PathVariable String id,@RequestBody Publish command){return service.publish(id,command.expectedVersion());}
    @GetMapping(ADMIN+"/history") public Object history(@PathVariable String id){return service.history(id);}
    @PostMapping(ADMIN+"/restore") public Object restore(@PathVariable String id,@RequestBody Restore command){return service.restoreToDraft(id,command.expectedVersion(),command.historyId());}
    @GetMapping("/bird/v1/nest-interactions/{id}") public Object live(@PathVariable String id){return service.live(id);}
}
