package com.yanji;

import java.time.LocalDate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/bird/v1/me/character-diaries/{characterId}")
public class CharacterDiaryController {
    private final CharacterDiaryService diaries;
    private final DiaryPlanService plans;
    private final DiaryDelayedReplyService delayedReplies;

    public CharacterDiaryController(CharacterDiaryService diaries, DiaryPlanService plans, DiaryDelayedReplyService delayedReplies) {
        this.diaries = diaries;
        this.plans = plans;
        this.delayedReplies = delayedReplies;
    }
    public record DraftReply(String text) {}

    @GetMapping
    public CharacterDiaryService.Calendar calendar(@RequestHeader(value="Authorization", required=false) String auth,
            @PathVariable String characterId, @RequestParam(required=false) String petId, @RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate to) {
        return diaries.calendar(auth, characterId, petId, from, to);
    }

    @GetMapping("/{date}")
    public CharacterDiaryService.Day day(@RequestHeader(value="Authorization", required=false) String auth,
            @PathVariable String characterId, @RequestParam(required=false) String petId, @PathVariable LocalDate date) {
        return diaries.day(auth, characterId, petId, date);
    }

    @PostMapping("/{date}/entries")
    public CharacterDiaryService.Day save(@RequestHeader(value="Authorization", required=false) String auth,
            @PathVariable String characterId, @RequestParam(required=false) String petId, @PathVariable LocalDate date, @RequestBody CharacterDiaryService.Input input) {
        return diaries.save(auth, characterId, petId, date, input);
    }

    @PostMapping("/{date}/messages/{id}/read")
    public CharacterDiaryService.Day read(@RequestHeader(value="Authorization", required=false) String auth,
            @PathVariable String characterId, @RequestParam(required=false) String petId, @PathVariable LocalDate date, @PathVariable String id) {
        return diaries.markRead(auth, characterId, petId, date, id);
    }

    @PostMapping("/{date}/letters/{letterId}/draft-reply")
    public java.util.Map<String, Object> draftReply(@RequestHeader(value="Authorization", required=false) String auth,
            @PathVariable String characterId, @RequestParam(required=false) String petId, @PathVariable LocalDate date,
            @PathVariable String letterId, @RequestBody DraftReply body) {
        delayedReplies.saveDraftReply(auth, characterId, petId, date, letterId, body == null ? null : body.text());
        return java.util.Map.of("saved", true);
    }

    @GetMapping("/plans")
    public java.util.List<DiaryPlanService.OpenPlan> plans(@RequestHeader(value="Authorization", required=false) String auth,
            @PathVariable String characterId, @RequestParam(required=false) String petId) {
        return plans.open(auth, characterId, petId);
    }

    @GetMapping("/plans/pending")
    public java.util.List<DiaryPlanService.Pending> pending(@RequestHeader(value="Authorization", required=false) String auth,
            @PathVariable String characterId, @RequestParam(required=false) String petId) {
        return plans.pending(auth, characterId, petId);
    }

    @PostMapping("/{date}/plans")
    public DiaryPlanService.Result analyze(@RequestHeader(value="Authorization", required=false) String auth,
            @PathVariable String characterId, @RequestParam(required=false) String petId, @PathVariable LocalDate date,
            @RequestBody DiaryPlanService.Analysis input) {
        return plans.analyze(auth, characterId, petId, date, input);
    }
}
