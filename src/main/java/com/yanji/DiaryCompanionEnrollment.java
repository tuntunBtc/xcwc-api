package com.yanji;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class DiaryCompanionEnrollment {
    static final Duration INTERVAL = Duration.ofHours(12);
    static final String BINDINGS = """
        FROM bird_binding bb JOIN bird b ON b.id=bb.bird_id AND b.active=TRUE
        JOIN content_entity e ON e.bird_id=bb.bird_id
        """;
    private final JdbcTemplate db;
    private final Clock clock;

    DiaryCompanionEnrollment(JdbcTemplate db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    private Instant enabledAt() {
        Timestamp enabled = db.queryForObject("SELECT enabled_at FROM character_diary_companion_state WHERE id=1", Timestamp.class);
        return enabled == null ? null : enabled.toInstant();
    }

    void opened(DiaryBook book) {
        if (!book.pet().isEmpty()) return;
        Instant enabled = enabledAt();
        if (enabled != null) enrollRole(book, clock.instant(), enabled);
    }

    void adopted(String user, String character, String pet) {
        Instant enabled = enabledAt();
        if (enabled != null) enrollPet(new DiaryBook(user, character, pet), clock.instant(), enabled);
    }

    void enrollPet(DiaryBook book, Instant start, Instant enabled) {
        db.update("DELETE FROM character_diary_companion WHERE user_id=? AND character_id=? AND pet_id=''",
                book.user(), book.character());
        enroll(book, start, enabled);
    }

    boolean hasActiveBinding(DiaryBook role) {
        return Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 " + BINDINGS +
                " WHERE bb.user_id=? AND e.character_id=?)", Boolean.class, role.user(), role.character()));
    }

    void enrollRole(DiaryBook book, Instant start, Instant enabled) {
        if (!hasActiveBinding(book)) enroll(book, start, enabled);
    }

    private void enroll(DiaryBook book, Instant start, Instant enabled) {
        Timestamp firstDue = Timestamp.from((start.isAfter(enabled) ? start : enabled).plus(INTERVAL));
        // A historical entry may surface after the user has reopened the notebook.
        // Only a first delivery can move earlier. Successful sends keep their own clock.
        db.update("""
            INSERT INTO character_diary_companion(user_id,character_id,pet_id,next_due_at)
            VALUES(?,?,?,?)
            ON DUPLICATE KEY UPDATE next_due_at=CASE WHEN last_sent_at IS NULL THEN LEAST(next_due_at,?) ELSE next_due_at END
            """, book.user(), book.character(), book.pet(), firstDue, firstDue);
    }
}
