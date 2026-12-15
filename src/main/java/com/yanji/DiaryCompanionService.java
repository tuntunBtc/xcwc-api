package com.yanji;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DiaryCompanionService {
    private static final int BATCH = 200;
    private record Cursor(Timestamp enabledAt, String binding, long entry) {}
    private record Binding(DiaryBook book, Instant hatched, boolean enrolled, String mappedRole) {}
    private record Activity(long sequence, DiaryBook book, String kind, Instant created) {}
    private final JdbcTemplate db;
    private final RegistrationService users;
    private final DiaryCompanionEnrollment enrollment;
    private final Clock clock;

    DiaryCompanionService(JdbcTemplate db, RegistrationService users, DiaryCompanionEnrollment enrollment, Clock clock) {
        this.db = db;
        this.users = users;
        this.enrollment = enrollment;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void discover() {
        Cursor cursor = db.queryForObject("""
            SELECT enabled_at,binding_cursor,entry_cursor FROM character_diary_companion_state WHERE id=1 FOR UPDATE
            """, (r,n) -> new Cursor(r.getTimestamp(1), r.getString(2), r.getLong(3)));
        Instant enabled = cursor.enabledAt() == null ? clock.instant() : cursor.enabledAt().toInstant();
        // First-time IP mapping can establish the diary identity after adoption.
        // Revisit bindings in bounded slices; diary entry sequence numbers move forward.
        var bindings = db.query("""
            SELECT bb.user_id,bb.diary_character_id,bb.id,bb.hatched_at,c.next_due_at,m.character_id
            FROM bird_binding bb
            LEFT JOIN content_entity m ON m.bird_id=bb.bird_id AND bb.diary_character_id IS NULL
            LEFT JOIN character_diary_companion c ON c.user_id=bb.user_id AND c.character_id=bb.diary_character_id AND c.pet_id=bb.id
            WHERE bb.id>? AND bb.released_at IS NULL ORDER BY bb.id LIMIT ?
            """, (r,n) -> new Binding(new DiaryBook(r.getString(1), r.getString(2), r.getString(3)),
                r.getTimestamp(4).toInstant(), r.getTimestamp(5) != null, r.getString(6)), cursor.binding(), BATCH);
        for (var row : bindings) {
            if (row.enrolled()) continue;
            var book = row.book();
            if (book.character() == null && DiaryBooks.id(row.mappedRole())) {
                // A legacy writer may have created a binding after the migration.
                // Recheck the current catalog mapping and pin only an unassigned book.
                int pinned = db.update("""
                    UPDATE bird_binding SET diary_character_id=?
                    WHERE id=? AND user_id=? AND diary_character_id IS NULL AND EXISTS (
                        SELECT 1 FROM content_entity m WHERE m.bird_id=bird_binding.bird_id AND m.character_id=?)
                    """, row.mappedRole(), book.pet(), book.user(), row.mappedRole());
                if (pinned == 0) continue;
                book = new DiaryBook(book.user(), row.mappedRole(), book.pet());
            }
            if (DiaryBooks.id(book.character())) enrollment.enrollPet(book, row.hatched(), enabled);
        }
        var activities = db.query("""
            SELECT sequence_no,user_id,character_id,pet_id,kind,created_at FROM character_diary_entry
            WHERE sequence_no>? ORDER BY sequence_no LIMIT ?
            """, (r,n) -> new Activity(r.getLong(1), new DiaryBook(r.getString(2), r.getString(3), r.getString(4)),
                r.getString(5), r.getTimestamp(6).toInstant()), cursor.entry(), BATCH);
        var usedRoles = new LinkedHashMap<DiaryBook,Instant>();
        for (var row : activities) {
            if (row.book().pet().isEmpty() && List.of("bird_line","owner_text","letter").contains(row.kind())) {
                usedRoles.merge(row.book(), row.created(), (a,b) -> a.isBefore(b) ? a : b);
            }
        }
        usedRoles.forEach((book,first) -> enrollment.enrollRole(book, first, enabled));
        String binding = bindings.size() < BATCH ? "" : bindings.getLast().book().pet();
        long entry = activities.isEmpty() ? cursor.entry() : activities.getLast().sequence();
        db.update("UPDATE character_diary_companion_state SET enabled_at=?,binding_cursor=?,entry_cursor=? WHERE id=1",
                Timestamp.from(enabled), binding, entry);
    }

    public List<DiaryBook> due() {
        Timestamp now = Timestamp.from(clock.instant());
        return db.query("""
            SELECT user_id,character_id,pet_id FROM character_diary_companion
            WHERE next_due_at<=? AND (retry_after IS NULL OR retry_after<=?)
            ORDER BY next_due_at,user_id,character_id,pet_id LIMIT ?
            """, (r,n) -> new DiaryBook(r.getString(1), r.getString(2), r.getString(3)), now, now, BATCH);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean deliver(DiaryBook book) {
        // Adoption and manual diary saves lock this same account first.
        if (db.queryForList("SELECT id FROM app_user WHERE id=? FOR UPDATE", String.class, book.user()).isEmpty()) return false;
        Instant now = clock.instant();
        Timestamp at = Timestamp.from(now);
        var slots = db.queryForList("SELECT next_due_at FROM character_diary_companion WHERE " + DiaryBook.MATCH +
                " AND next_due_at<=? AND (retry_after IS NULL OR retry_after<=?) FOR UPDATE",
                Timestamp.class, book.user(), book.character(), book.pet(), at, at);
        if (slots.isEmpty()) return false;
        if (!eligible(book)) {
            db.update("DELETE FROM character_diary_companion WHERE " + DiaryBook.MATCH, book.user(), book.character(), book.pet());
            return false;
        }
        Instant dueAt = slots.getFirst().toInstant();
        byte[] key = deliveryKey(book, dueAt);
        var existing = db.queryForList("SELECT created_at FROM character_diary_entry WHERE " + DiaryBook.MATCH +
                " AND request_id=?", Timestamp.class, book.user(), book.character(), book.pet(), key);
        if (!existing.isEmpty()) {
            Timestamp sent = existing.getFirst();
            db.update("UPDATE character_diary_companion SET next_due_at=?,last_sent_at=?,retry_after=NULL WHERE " + DiaryBook.MATCH,
                    Timestamp.from(sent.toInstant().plus(DiaryCompanionEnrollment.INTERVAL)), sent,
                    book.user(), book.character(), book.pet());
            return false;
        }
        var localTime = now.atZone(PetDiaryService.BUSINESS_ZONE).toLocalDateTime();
        boolean hasWriting = Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM character_diary_entry WHERE " +
                        DiaryBook.MATCH + " AND kind IN ('owner_text','letter') AND created_at BETWEEN ? AND ? AND LENGTH(TRIM(body))>0)",
                Boolean.class, book.user(), book.character(), book.pet(), Timestamp.from(now.minus(Duration.ofHours(24))), at));
        String body = DiaryCompanionText.compose(book, dueAt, localTime, hasWriting);
        db.update("""
            INSERT INTO character_diary_entry(id,user_id,character_id,pet_id,diary_date,request_id,kind,body,created_at)
            VALUES(?,?,?,?,?,?,'owner_message',?,?)
            """, users.randomKey(16), book.user(), book.character(), book.pet(), localTime.toLocalDate(), key, body, at);
        db.update("UPDATE character_diary_companion SET next_due_at=?,last_sent_at=?,retry_after=NULL WHERE " + DiaryBook.MATCH,
                Timestamp.from(now.plus(DiaryCompanionEnrollment.INTERVAL)), at, book.user(), book.character(), book.pet());
        return true;
    }

    private boolean eligible(DiaryBook book) {
        if (book.pet().isEmpty()) return !enrollment.hasDiaryBinding(book);
        return !db.queryForList("SELECT id FROM bird_binding WHERE user_id=? AND diary_character_id=? AND id=? AND released_at IS NULL FOR UPDATE",
                String.class, book.user(), book.character(), book.pet()).isEmpty();
    }

    private static byte[] deliveryKey(DiaryBook book, Instant due) {
        String hash = RegistrationService.digest(book.pet() + "/" + due);
        // Byte 2 distinguishes these messages from manual requests and plan reminders.
        return HexFormat.of().parseHex("02" + hash);
    }

    public void retryLater(DiaryBook book) {
        Instant now = clock.instant();
        db.update("UPDATE character_diary_companion SET retry_after=? WHERE " + DiaryBook.MATCH + " AND next_due_at<=?",
                Timestamp.from(now.plus(Duration.ofMinutes(2))), book.user(), book.character(), book.pet(), Timestamp.from(now));
    }
}
