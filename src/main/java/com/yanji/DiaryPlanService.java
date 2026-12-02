package com.yanji;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DiaryPlanService {
    public record Change(String action, String targetId, LocalDate eventDate, String description, String timing) {}
    public record Analysis(Long ownerRevision, List<Change> changes) {}
    public record OpenPlan(String id, LocalDate sourceDate, LocalDate eventDate, String description, String timing) {}
    public record Pending(LocalDate sourceDate, long ownerRevision, String ownerText) {}
    public record Result(boolean applied) {}
    private record Ticket(String id,long revision,boolean pending) {}
    private record Terms(LocalDate date,String description,String timing) {}
    private record Origin(boolean enabled,Terms base,String state) {}
    private static final String IN_BOOK = "a.user_id=? AND a.character_id=? AND a.pet_id=?";
    private final JdbcTemplate db;
    private final DiaryBooks books;
    private final RegistrationService users;
    private final Clock clock;

    public DiaryPlanService(JdbcTemplate db, DiaryBooks books, RegistrationService users, Clock clock) {
        this.db=db; this.books=books; this.users=users; this.clock=clock;
    }
    private LocalDate today() { return clock.instant().atZone(PetDiaryService.BUSINESS_ZONE).toLocalDate(); }

    private Ticket ticket(DiaryBook book, LocalDate date) {
        return db.query("SELECT id,owner_revision,pending FROM character_diary_analysis WHERE " + DiaryBook.MATCH + " AND source_date=?",
            (r,n) -> new Ticket(r.getString(1),r.getLong(2),r.getBoolean(3)), book.user(),book.character(),book.pet(),date)
            .stream().findFirst().orElse(null);
    }

    boolean pending(DiaryBook book, LocalDate date) {
        Ticket ticket=ticket(book,date);
        return ticket!=null && ticket.pending();
    }

    public List<OpenPlan> open(String auth,String role,String pet) {
        DiaryBook b=books.resolve(auth,role,pet);
        return db.query("""
            SELECT p.id,a.source_date,p.event_date,p.description,p.timing
            FROM character_diary_plan p JOIN character_diary_analysis a ON p.origin_id=a.id
            WHERE """ + " " + IN_BOOK + " AND p.state IN ('pending','held') AND p.event_date>=? ORDER BY p.event_date,p.id",
            (r,n)->new OpenPlan(r.getString(1),r.getObject(2,LocalDate.class),r.getObject(3,LocalDate.class),r.getString(4),r.getString(5)),
            b.user(),b.character(),b.pet(),today());
    }

    public List<Pending> pending(String auth,String role,String pet) {
        DiaryBook b=books.resolve(auth,role,pet);
        return db.query("""
            SELECT a.source_date,a.owner_revision,e.body FROM character_diary_analysis a
            JOIN character_diary_entry e ON a.user_id=e.user_id AND a.character_id=e.character_id AND a.pet_id=e.pet_id
                AND a.source_date=e.diary_date AND e.kind='owner_text' AND e.owner_revision=a.owner_revision-1
            WHERE """ + " " + IN_BOOK + " AND a.pending=TRUE ORDER BY a.source_date LIMIT 3",
            (r,n)->new Pending(r.getObject(1,LocalDate.class),r.getLong(2),r.getString(3)),b.user(),b.character(),b.pet());
    }

    // Called in the same transaction as the new owner text, under its owner's row lock.
    void textChanged(DiaryBook b, LocalDate date,long revision,boolean requested) {
        Ticket old=ticket(b,date);
        if (old==null) {
            if (requested) db.update("""
                INSERT INTO character_diary_analysis(id,user_id,character_id,pet_id,source_date,owner_revision,pending)
                VALUES(?,?,?,?,?,?,TRUE)
                """,users.randomKey(16),b.user(),b.character(),b.pet(),date,revision);
            return;
        }
        String id=old.id();
        var affected=new LinkedHashSet<>(db.queryForList("SELECT plan_id FROM character_diary_plan_change WHERE analysis_id=?",String.class,id));
        affected.addAll(db.queryForList("SELECT id FROM character_diary_plan WHERE origin_id=? AND enabled=TRUE AND state<>'sent'",String.class,id));
        // A previously cancelled or rescheduled plan may be due during reparsing. Make
        // the reverted terms visible for matching, while suppressing delivery until this revision settles.
        affected.addAll(releaseHolds(id));
        if (requested) for (String plan : affected) {
            db.update("INSERT INTO character_diary_plan_hold(plan_id,analysis_id) VALUES(?,?)",plan,id);
        }
        db.update("DELETE FROM character_diary_plan_change WHERE analysis_id=?",id);
        db.update("UPDATE character_diary_plan SET enabled=FALSE WHERE origin_id=? AND enabled=TRUE AND state<>'sent'",id);
        db.update("UPDATE character_diary_analysis SET owner_revision=?,pending=? WHERE id=?",revision,requested,id);
        affected.forEach(this::refresh);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Result analyze(String auth,String role,String pet,LocalDate source,Analysis input) {
        DiaryBook b=books.resolve(auth,role,pet);
        books.lock(b.user());
        if (input==null || input.ownerRevision()==null || input.ownerRevision()<1 || input.changes()==null || input.changes().size()>10)
            throw invalid();
        Ticket ticket=ticket(b,source);
        if (ticket==null || ticket.revision()!=input.ownerRevision())
            throw DiaryBooks.fail(HttpStatus.CONFLICT,"OWNER_REVISION_CONFLICT");
        if (!ticket.pending()) return new Result(true);
        var affected=new LinkedHashSet<>(releaseHolds(ticket.id()));
        var targets=new HashSet<String>();
        for (Change change : input.changes()) {
            if (change==null || change.action()==null) throw invalid();
            switch (change.action()) {
                case "add" -> {
                    if (change.targetId()!=null || !validDate(change.eventDate(),source) || !description(change.description()) ||
                            !timing(change.timing())) throw invalid();
                    if (!change.eventDate().isBefore(today())) affected.add(add(ticket.id(),change));
                }
                case "cancel","reschedule" -> {
                    if (!DiaryBooks.id(change.targetId()) || !targets.add(change.targetId())) throw invalid();
                    boolean cancel="cancel".equals(change.action());
                    if (cancel && (change.eventDate()!=null || change.description()!=null || change.timing()!=null) ||
                            !cancel && (!validDate(change.eventDate(),source) ||
                            change.description()!=null && !description(change.description()) || !timing(change.timing()))) throw invalid();
                    // Never resolve a target by name. A selected plan must belong to this book and a different source.
                    var states=db.queryForList("""
                        SELECT p.state FROM character_diary_plan p JOIN character_diary_analysis a ON p.origin_id=a.id
                        WHERE """ + " " + IN_BOOK+" AND p.id=? AND a.id<>?",String.class,b.user(),b.character(),b.pet(),change.targetId(),ticket.id());
                    if (states.isEmpty()) throw DiaryBooks.fail(HttpStatus.NOT_FOUND,"DIARY_PLAN_NOT_FOUND");
                    if (!List.of("pending","held").contains(states.getFirst())) continue; // Already sent/cancelled while the model was working.
                    db.update("""
                        INSERT INTO character_diary_plan_change(plan_id,analysis_id,action_code,event_date,description,timing)
                        VALUES(?,?,?,?,?,?)
                        """,change.targetId(),ticket.id(),change.action(),change.eventDate(),
                        change.description()==null?null:change.description().strip(),change.timing());
                    affected.add(change.targetId());
                }
                default -> throw invalid();
            }
        }
        affected.forEach(this::refresh);
        db.update("UPDATE character_diary_analysis SET pending=FALSE WHERE id=?",ticket.id());
        return new Result(true);
    }

    private List<String> releaseHolds(String sourceId) {
        var affected=db.queryForList("SELECT plan_id FROM character_diary_plan_hold WHERE analysis_id=?",String.class,sourceId);
        db.update("DELETE FROM character_diary_plan_hold WHERE analysis_id=?",sourceId);
        return affected;
    }

    private static boolean validDate(LocalDate date,LocalDate source) {
        return date!=null && !date.isBefore(source) && date.getYear()<=9999;
    }
    private static boolean timing(String value) { return value==null || value.equals("eve") || value.equals("day"); }
    private static boolean description(String s) {
        return s!=null && !s.isBlank() && s.strip().codePointCount(0,s.strip().length())<=120 &&
            s.codePoints().noneMatch(Character::isISOControl);
    }
    private static RegistrationService.Failure invalid() { return DiaryBooks.fail(HttpStatus.BAD_REQUEST,"INVALID_DIARY_PLAN"); }

    private String add(String origin,Change change) {
        String description=change.description().strip();
        String timing=change.timing()==null?"eve":change.timing();
        String signature=RegistrationService.digest(change.eventDate()+"/"+timing+"/"+description);
        var prior=db.queryForList("SELECT id FROM character_diary_plan WHERE origin_id=? AND signature=?",String.class,origin,signature);
        if (!prior.isEmpty()) {
            db.update("UPDATE character_diary_plan SET enabled=TRUE WHERE id=?",prior.getFirst());
            return prior.getFirst();
        }
        String id=users.randomKey(16);
        db.update("""
            INSERT INTO character_diary_plan(id,origin_id,signature,enabled,base_date,base_description,base_timing,
                event_date,description,timing,state) VALUES(?,?,?,TRUE,?,?,?,?,?,?,'inactive')
            """,id,origin,signature,change.eventDate(),description,timing,change.eventDate(),description,timing);
        return id;
    }

    private void refresh(String id) {
        Origin origin=db.queryForObject("""
            SELECT enabled,base_date,base_description,base_timing,state FROM character_diary_plan WHERE id=?
            """,(r,n)->new Origin(r.getBoolean(1),new Terms(r.getObject(2,LocalDate.class),r.getString(3),r.getString(4)),r.getString(5)),id);
        if (origin.state().equals("sent")) return;
        boolean enabled=origin.enabled();
        Terms terms=origin.base();
        var changes=db.query("""
            SELECT c.action_code,c.event_date,c.description,c.timing FROM character_diary_plan_change c
            JOIN character_diary_analysis a ON a.id=c.analysis_id WHERE c.plan_id=? ORDER BY a.source_date
            """,(r,n)->new Change(r.getString(1),id,r.getObject(2,LocalDate.class),r.getString(3),r.getString(4)),id);
        for (Change change : changes) {
            if (change.action().equals("cancel")) enabled=false;
            else {
                enabled=origin.enabled();
                terms=new Terms(change.eventDate(),Objects.requireNonNullElse(change.description(),terms.description()),
                    Objects.requireNonNullElse(change.timing(),terms.timing()));
            }
        }
        String state=!enabled?"inactive":terms.date().isBefore(today())?"expired":"pending";
        if (state.equals("pending") && Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM character_diary_plan_hold WHERE plan_id=?)",Boolean.class,id))) state="held";
        boolean eve=terms.timing().equals("eve");
        Instant due=(eve?terms.date().minusDays(1):terms.date()).atTime(eve?LocalTime.of(20,0):LocalTime.of(9,0))
            .atZone(PetDiaryService.BUSINESS_ZONE).toInstant();
        db.update("UPDATE character_diary_plan SET event_date=?,description=?,timing=?,due_at=?,state=? WHERE id=?",
            terms.date(),terms.description(),terms.timing(),state.equals("pending")?Timestamp.from(due):null,state,id);
    }

    public List<String> due() {
        return db.queryForList("""
            SELECT id FROM character_diary_plan WHERE state='pending' AND due_at<=? ORDER BY due_at,id LIMIT 100
            """,String.class,Timestamp.from(clock.instant()));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void deliver(String id) {
        var book=db.query("""
            SELECT a.user_id,a.character_id,a.pet_id FROM character_diary_plan p JOIN character_diary_analysis a ON a.id=p.origin_id
            WHERE p.id=?
            """,(r,n)->new DiaryBook(r.getString(1),r.getString(2),r.getString(3)),id).stream().findFirst().orElse(null);
        if (book==null) return;
        books.lock(book.user());
        Instant now=clock.instant();
        var due=db.query("""
            SELECT event_date,description,timing FROM character_diary_plan WHERE id=? AND state='pending' AND due_at<=?
            """,(r,n)->new Terms(r.getObject(1,LocalDate.class),r.getString(2),r.getString(3)),id,Timestamp.from(now));
        if (due.isEmpty()) return;
        var plan=due.getFirst();
        var date=now.atZone(PetDiaryService.BUSINESS_ZONE).toLocalDate();
        if (plan.date().isBefore(date)) {
            db.update("UPDATE character_diary_plan SET state='expired',due_at=NULL WHERE id=?",id);
            return;
        }
        String when=plan.date().equals(date)?"今天":"明天";
        String text="你在日记里提过「"+plan.description()+"」，就是"+when+"了。我替你记着呢。";
        // Leading byte 1 is reserved for server delivery. Physical user keys start with 0,
        // and pre-adoption legacy keys always start with an ASCII request-id character.
        byte[] key=("\u0001"+id).getBytes(StandardCharsets.US_ASCII);
        db.update("""
            INSERT INTO character_diary_entry(id,user_id,character_id,pet_id,diary_date,request_id,kind,body,created_at)
            VALUES(?,?,?,?,?,?,'owner_message',?,?)
            """,users.randomKey(16),book.user(),book.character(),book.pet(),date,key,text,Timestamp.from(now));
        db.update("UPDATE character_diary_plan SET state='sent',due_at=NULL WHERE id=?",id);
    }
}
