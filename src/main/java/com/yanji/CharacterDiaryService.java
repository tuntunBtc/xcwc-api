package com.yanji;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class CharacterDiaryService {
    public record Input(String kind, String requestId, String text, String letterId, Long ownerRevision, Boolean analyzePlans) {}
    public record Letter(String id, String text, String reply, Instant readAt, Instant createdAt) {}
    public record Message(String id, String text, Instant readAt, Instant createdAt) {}
    public record Day(LocalDate date, String text, String ownerText, long ownerRevision,
                      List<Letter> letters, List<Message> ownerMessages, long unreadCount, boolean plansPending,
                      List<PetDiaryService.Activity> activities) {}
    public record Summary(LocalDate date, long unreadCount) {}
    public record Calendar(LocalDate today, long unreadCount, LocalDate unreadDate, List<Summary> days) {}
    private record Row(String id, LocalDate date, String kind, String text, String letterId, Long revision,
                       Instant createdAt, Instant readAt) {}
    private static final String SCOPE = " FROM character_diary_entry WHERE " + DiaryBook.MATCH + " ";
    private static final String COLUMNS = "SELECT id,diary_date,kind,body,letter_id,owner_revision,created_at,read_at ";
    private static final String UNREAD = "kind IN ('reply','owner_message') AND read_at IS NULL";
    private final JdbcTemplate db;
    private final RegistrationService users;
    private final DiaryBooks books;
    private final DiaryPlanService plans;
    private final DiaryCompanionEnrollment companions;
    private final DiaryDelayedReplyService delayedReplies;
    private final PetDiaryService petDiaries;
    private final Clock clock;

    public CharacterDiaryService(JdbcTemplate db, RegistrationService users, DiaryBooks books, DiaryPlanService plans,
                                 DiaryCompanionEnrollment companions, DiaryDelayedReplyService delayedReplies,
                                 PetDiaryService petDiaries, Clock clock) {
        this.db = db;
        this.users = users;
        this.books = books;
        this.plans = plans;
        this.companions = companions;
        this.delayedReplies = delayedReplies;
        this.petDiaries = petDiaries;
        this.clock = clock;
    }

    public Calendar calendar(String auth, String character, String pet, LocalDate from, LocalDate to) {
        DiaryBook book = books.resolve(auth, character, pet);
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= 62)
            throw invalid("INVALID_DIARY_RANGE");
        List<Summary> days = db.query("SELECT diary_date,SUM(CASE WHEN " + UNREAD + " THEN 1 ELSE 0 END) " +
                    SCOPE + "AND diary_date BETWEEN ? AND ? GROUP BY diary_date ORDER BY diary_date",
                (r,n) -> new Summary(r.getObject(1, LocalDate.class), r.getLong(2)), book.user(), book.character(), book.pet(), from, to);
        return db.queryForObject("SELECT COUNT(*),MAX(diary_date) " + SCOPE + "AND " + UNREAD,
                (r,n) -> new Calendar(today(), r.getLong(1), r.getObject(2, LocalDate.class), days), book.user(), book.character(), book.pet());
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Day day(String auth, String character, String pet, LocalDate date) {
        DiaryBook book = books.resolve(auth, character, pet);
        checkDate(date);
        if (date.equals(today())) companions.opened(book);
        return load(book, date);
    }

    private LocalDate today() { return clock.instant().atZone(PetDiaryService.BUSINESS_ZONE).toLocalDate(); }
    private void checkDate(LocalDate date) {
        if (date == null || date.isAfter(today())) throw invalid("INVALID_DIARY_DATE");
    }

    private static RegistrationService.Failure invalid(String code) {
        return ContentService.failure(HttpStatus.BAD_REQUEST, code);
    }
    private static RegistrationService.Failure conflict(String code) {
        return ContentService.failure(HttpStatus.CONFLICT, code);
    }
    private static boolean isId(String id) { return id != null && id.matches("[0-9a-f]{32}"); }

    private static Row row(ResultSet r, int index) throws SQLException {
        Timestamp read = r.getTimestamp("read_at");
        return new Row(r.getString("id"), r.getObject("diary_date", LocalDate.class), r.getString("kind"),
                r.getString("body"), r.getString("letter_id"), r.getObject("owner_revision", Long.class),
                r.getTimestamp("created_at").toInstant(), read == null ? null : read.toInstant());
    }

    private Day load(DiaryBook book, LocalDate date) {
        var rows = db.query(COLUMNS + SCOPE + "AND diary_date=? ORDER BY sequence_no",
                CharacterDiaryService::row, book.user(), book.character(), book.pet(), date);
        var lines = new ArrayList<String>();
        var letters = new LinkedHashMap<String, Letter>();
        var messages = new ArrayList<Message>();
        String ownerText = "";
        long revision = 0, unread = 0;
        for (Row item : rows) {
            switch (item.kind()) {
                case "bird_line" -> lines.add(item.text());
                case "owner_text" -> {
                    ownerText = item.text();
                    revision = item.revision() + 1;
                }
                case "letter" -> letters.put(item.id(), new Letter(item.id(), item.text(), null, null, item.createdAt()));
                case "reply" -> {
                    Letter letter = letters.get(item.letterId());
                    letters.put(letter.id(), new Letter(letter.id(), letter.text(), item.text(), item.readAt(), letter.createdAt()));
                    if (item.readAt() == null) unread++;
                }
                case "owner_message" -> {
                    messages.add(new Message(item.id(), item.text(), item.readAt(), item.createdAt()));
                    if (item.readAt() == null) unread++;
                }
                default -> throw new IllegalStateException("Unknown diary entry kind");
            }
        }
        return new Day(date, String.join("\n", lines), ownerText, revision, List.copyOf(letters.values()), messages, unread, plans.pending(book,date), book.pet().isEmpty() ? List.of() : petDiaries.recordedFacts(book.pet(), date));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Day save(String auth, String character, String pet, LocalDate date, Input input) {
        DiaryBook book = books.resolve(auth, character, pet);
        checkDate(date);
        if (input == null || input.kind() == null || input.requestId() == null ||
                !input.requestId().matches("[a-zA-Z0-9_:-]{1,64}")) throw invalid("INVALID_DIARY_ENTRY");
        int limit = switch (input.kind()) {
            case "owner_text" -> 5000;
            case "letter" -> 500;
            case "bird_line","reply","owner_message" -> 800;
            default -> throw invalid("INVALID_DIARY_ENTRY");
        };
        String text = input.text() == null ? "" : input.text().strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > limit ||
                text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t' && c != '\r'))
            throw invalid("INVALID_DIARY_TEXT");
        boolean requiresRevision = input.kind().equals("owner_text") || input.kind().equals("owner_message");
        if (requiresRevision != (input.ownerRevision() != null) || requiresRevision && input.ownerRevision() < 0 ||
                input.kind().equals("reply") != (input.letterId() != null) ||
                input.letterId() != null && !isId(input.letterId())) throw invalid("INVALID_DIARY_ENTRY");

        // Serialize first writes as well as retries; a private day need not exist yet.
        books.lock(book.user());
        byte[] key = book.requestKey(input.requestId());
        var saved = db.query(COLUMNS + SCOPE + "AND request_id=?", CharacterDiaryService::row, book.user(), book.character(), book.pet(), key);
        if (!saved.isEmpty()) {
            Row previous = saved.getFirst();
            if (!previous.date().equals(date) || !previous.kind().equals(input.kind()) || !previous.text().equals(text) ||
                    !Objects.equals(previous.letterId(), input.letterId()) || !Objects.equals(previous.revision(), input.ownerRevision()))
                throw conflict("IDEMPOTENCY_CONFLICT");
            return load(book, date);
        }
        if (requiresRevision || input.letterId() != null) {
            Day day = load(book, date);
            if (requiresRevision && input.ownerRevision() != day.ownerRevision()) throw conflict("OWNER_REVISION_CONFLICT");
            if (input.kind().equals("owner_message") && day.ownerText().isEmpty()) throw conflict("OWNER_DIARY_EMPTY");
            if (input.letterId() != null) {
                var letter = day.letters().stream().filter(l -> l.id().equals(input.letterId())).findFirst()
                        .orElseThrow(() -> ContentService.failure(HttpStatus.NOT_FOUND, "DIARY_LETTER_NOT_FOUND"));
                if (letter.reply() != null) throw conflict("LETTER_ALREADY_REPLIED");
            }
        }
        String entryId = users.randomKey(16);
        db.update("""
                INSERT INTO character_diary_entry
                (id,user_id,character_id,pet_id,diary_date,request_id,kind,body,letter_id,owner_revision,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, entryId, book.user(), book.character(), book.pet(), date, key, input.kind(), text,
                input.letterId(), input.ownerRevision(), Timestamp.from(clock.instant()));
        if (input.kind().equals("letter")) delayedReplies.schedule(entryId, book, date, text);
        if (input.kind().equals("owner_text")) plans.textChanged(book, date, input.ownerRevision()+1, Boolean.TRUE.equals(input.analyzePlans()));
        companions.opened(book);
        return load(book, date);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Day markRead(String auth, String character, String pet, LocalDate date, String id) {
        DiaryBook book = books.resolve(auth, character, pet);
        checkDate(date);
        if (!isId(id)) throw invalid("INVALID_MESSAGE_ID");
        String where = " WHERE " + DiaryBook.MATCH + " AND diary_date=? " +
                "AND ((kind='reply' AND letter_id=?) OR (kind='owner_message' AND id=?))";
        int changed = db.update("UPDATE character_diary_entry SET read_at=COALESCE(read_at,?)" + where,
                Timestamp.from(clock.instant()), book.user(), book.character(), book.pet(), date, id, id);
        if (changed == 0 && db.queryForObject("SELECT COUNT(*) FROM character_diary_entry" + where,
                Integer.class, book.user(), book.character(), book.pet(), date, id, id) == 0)
            throw ContentService.failure(HttpStatus.NOT_FOUND, "DIARY_MESSAGE_NOT_FOUND");
        return load(book, date);
    }
}
