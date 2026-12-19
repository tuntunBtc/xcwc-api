package com.yanji;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DiaryDelayedReplyService {
    static final int MIN_DELAY_SECONDS = 5 * 60;
    static final int MAX_DELAY_SECONDS = 30 * 60;
    private static final int BATCH = 100;
    private static final List<String> WARM_REPLIES = List.of(
        "收到你的留言啦！我刚刚理了理羽毛，把你的话认真记在小本本里了，今天也要开心呀～",
        "啾啾～看到你的来信好开心！我把这段小心事收藏好啦，不管你在忙什么，我都在小窝里陪着你。",
        "刚刚飞回窗台就看到你的留言啦！听你分享真好，记得按时吃饭喝水，下次再听你讲更多故事～",
        "你的留言我反复读了两遍呢！谢谢你愿意告诉我这些，风轻轻吹过的时候，我也在悄悄为你加油哦。",
        "啾～刚从小憩里醒来就收到你的信！我已经把这份心情收进羽毛口袋里啦，晚点再一起晒太阳吧。"
    );

    public record PendingReply(String letterId, String userId, String characterId, String petId,
                               LocalDate diaryDate, String letterText, String draftReply, Instant dueAt) {}

    private final JdbcTemplate db;
    private final RegistrationService users;
    private final DiaryBooks books;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public DiaryDelayedReplyService(JdbcTemplate db, RegistrationService users, DiaryBooks books, Clock clock) {
        this.db = db;
        this.users = users;
        this.books = books;
        this.clock = clock;
    }

    int nextDelaySeconds() {
        return MIN_DELAY_SECONDS + random.nextInt(MAX_DELAY_SECONDS - MIN_DELAY_SECONDS + 1);
    }

    public Instant schedule(String letterId, DiaryBook book, LocalDate date, String letterText) {
        Instant now = clock.instant();
        Instant dueAt = now.plusSeconds(nextDelaySeconds());
        String safeText = letterText == null ? "" : letterText.substring(0, Math.min(letterText.length(), 600));
        db.update("""
            INSERT INTO character_diary_delayed_reply
            (letter_id, user_id, character_id, pet_id, diary_date, letter_text, draft_reply, due_at, delivered_at, created_at)
            VALUES (?,?,?,?,?,?,NULL,?,NULL,?)
            """, letterId, book.user(), book.character(), book.pet(), date, safeText, Timestamp.from(dueAt), Timestamp.from(now));
        return dueAt;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void saveDraftReply(String auth, String characterId, String petId, LocalDate date, String letterId, String draftText) {
        DiaryBook book = books.resolve(auth, characterId, petId);
        if (letterId == null || !letterId.matches("[0-9a-f]{32}")) {
            throw ContentService.failure(HttpStatus.BAD_REQUEST, "INVALID_MESSAGE_ID");
        }
        String text = draftText == null ? "" : draftText.strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > 800) {
            throw ContentService.failure(HttpStatus.BAD_REQUEST, "INVALID_DIARY_TEXT");
        }
        db.update("""
            UPDATE character_diary_delayed_reply
            SET draft_reply=?
            WHERE letter_id=? AND user_id=? AND character_id=? AND pet_id=? AND diary_date=? AND delivered_at IS NULL
            """, text, letterId, book.user(), book.character(), book.pet(), date);
    }

    public List<PendingReply> due() {
        Timestamp now = Timestamp.from(clock.instant());
        return db.query("""
            SELECT letter_id, user_id, character_id, pet_id, diary_date, letter_text, draft_reply, due_at
            FROM character_diary_delayed_reply
            WHERE delivered_at IS NULL AND due_at <= ?
            ORDER BY due_at, letter_id
            LIMIT ?
            """, (r, n) -> new PendingReply(
                r.getString("letter_id"),
                r.getString("user_id"),
                r.getString("character_id"),
                r.getString("pet_id"),
                r.getObject("diary_date", LocalDate.class),
                r.getString("letter_text"),
                r.getString("draft_reply"),
                r.getTimestamp("due_at").toInstant()
            ), now, BATCH);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean deliver(PendingReply item) {
        if (db.queryForList("SELECT id FROM app_user WHERE id=? FOR UPDATE", String.class, item.userId()).isEmpty()) {
            return false;
        }
        Instant now = clock.instant();
        var pending = db.queryForList("""
            SELECT draft_reply FROM character_diary_delayed_reply
            WHERE letter_id=? AND delivered_at IS NULL AND due_at<=? FOR UPDATE
            """, String.class, item.letterId(), Timestamp.from(now));
        if (pending.isEmpty()) return false;
        String draft = pending.getFirst();
        DiaryBook book = new DiaryBook(item.userId(), item.characterId(), item.petId());
        Integer existing = db.queryForObject(
            "SELECT COUNT(*) FROM character_diary_entry WHERE " + DiaryBook.MATCH + " AND kind='reply' AND letter_id=?",
            Integer.class, book.user(), book.character(), book.pet(), item.letterId());
        if (existing == null || existing == 0) {
            String body = (draft != null && !draft.isBlank()) ? draft.strip() : composeFallback(item.letterId(), item.letterText());
            byte[] key = deliveryKey(item.letterId());
            db.update("""
                INSERT INTO character_diary_entry
                (id, user_id, character_id, pet_id, diary_date, request_id, kind, body, letter_id, owner_revision, created_at)
                VALUES (?,?,?,?,?,?,'reply',?,?,NULL,?)
                """, users.randomKey(16), book.user(), book.character(), book.pet(), item.diaryDate(),
                key, body, item.letterId(), Timestamp.from(now));
        }
        db.update("UPDATE character_diary_delayed_reply SET delivered_at=? WHERE letter_id=? AND delivered_at IS NULL",
            Timestamp.from(now), item.letterId());
        return true;
    }

    private static String composeFallback(String letterId, String letterText) {
        int index = Math.floorMod((letterId + ":" + (letterText == null ? "" : letterText)).hashCode(), WARM_REPLIES.size());
        return WARM_REPLIES.get(index);
    }

    private static byte[] deliveryKey(String letterId) {
        String hash = RegistrationService.digest("delayed_reply/" + letterId);
        // Byte 3 distinguishes delayed letter replies from manual (00), plan (01), and companion (02) entries.
        return HexFormat.of().parseHex("03" + hash);
    }
}
