package com.yanji;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

record DiaryBook(String user, String character, String pet) {
    static final String MATCH = "user_id=? AND character_id=? AND pet_id=?";

    byte[] requestKey(String request) {
        // V22 already enforces uniqueness by user and character. Keep its original ASCII keys
        // for pre-adoption notebooks and reserve a binary namespace for each physical binding.
        if (pet.isEmpty()) return request.getBytes(StandardCharsets.US_ASCII);
        byte[] hash = HexFormat.of().parseHex(RegistrationService.digest(pet + "/" + request));
        byte[] key = new byte[1 + hash.length];
        System.arraycopy(hash, 0, key, 1, hash.length);
        return key;
    }
}

@Component
class DiaryBooks {
    private final JdbcTemplate db;
    private final RegistrationService users;
    private final ContentService content;

    DiaryBooks(JdbcTemplate db, RegistrationService users, ContentService content) {
        this.db = db;
        this.users = users;
        this.content = content;
    }

    DiaryBook resolve(String auth, String character, String pet) {
        String user = users.userId(auth);
        if (!id(character)) throw fail(HttpStatus.BAD_REQUEST, "INVALID_CHARACTER_ID");
        if (pet != null) {
            if (!id(pet)) throw fail(HttpStatus.BAD_REQUEST, "INVALID_PET_ID");
            // Older clients send the current catalog role. Resolve that alias only for
            // its verified owner and binding, and always read/write the pinned role.
            var roles = db.queryForList("""
                SELECT bb.diary_character_id FROM bird_binding bb
                LEFT JOIN content_entity e ON e.bird_id=bb.bird_id
                WHERE bb.id=? AND bb.user_id=? AND bb.released_at IS NULL AND bb.diary_character_id IS NOT NULL
                  AND (bb.diary_character_id=? OR e.character_id=?)
                """, String.class, pet, user, character, character);
            if (roles.isEmpty()) throw fail(HttpStatus.NOT_FOUND, "PET_NOT_FOUND");
            return new DiaryBook(user, roles.getFirst(), pet);
        } else if (BrandIpContent.character(content.published(), character) == null &&
            !Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM character_diary_entry WHERE " +
                DiaryBook.MATCH + ")", Boolean.class, user, character, ""))) {
            throw fail(HttpStatus.NOT_FOUND, "CHARACTER_NOT_FOUND");
        }
        return new DiaryBook(user, character, pet == null ? "" : pet);
    }

    void lock(String user) {
        db.queryForObject("SELECT id FROM app_user WHERE id=? FOR UPDATE", String.class, user);
    }
    static boolean id(String value) { return value != null && value.matches("[0-9a-f]{32}"); }
    static RegistrationService.Failure fail(HttpStatus status, String code) {
        return ContentService.failure(status, code);
    }
}
