package com.yanji;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DiaryBindingMigrationTest {
    @Test void existingPrivateHistoryWinsOverCatalogAndRoleOnlyHistoryStaysSeparate() {
        var ds = new DriverManagerDataSource(
                "jdbc:h2:mem:diary_binding_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(ds).target("23.1").load().migrate();
        var db = new JdbcTemplate(ds);
        String user = "a".repeat(32);
        String original = "b".repeat(32);
        String catalog = "c".repeat(32);
        db.update("INSERT INTO app_user(id,username,password_hash,created_at) VALUES(?,?,?,CURRENT_TIMESTAMP)",
                user, "fixture", "fixture");
        String adopted = binding(db, user, "1");
        String legacy = binding(db, user, "2");
        String unmapped = binding(db, user, "3");
        db.update("INSERT INTO content_entity(bird_id,character_id) VALUES(?,?),(?,?)", adopted, catalog, legacy, catalog);
        entry(db, user, original, adopted, "历史实体日记");
        entry(db, user, original, "", "角色手账");

        Flyway.configure().dataSource(ds).load().migrate();
        assertThat(savedRole(db, adopted)).isEqualTo(original);
        assertThat(savedRole(db, legacy)).isEqualTo(catalog);
        assertThat(savedRole(db, unmapped)).isNull();
        assertThat(db.queryForObject("SELECT body FROM character_diary_entry WHERE user_id=? AND pet_id=''",
                String.class, user)).isEqualTo("角色手账");
    }

    private static String binding(JdbcTemplate db, String user, String digit) {
        String id = digit.repeat(32);
        db.update("INSERT INTO bird(id,type_id,name,claim_hash,created_at) VALUES(?,?,?,?,CURRENT_TIMESTAMP)",
                id, "fixture", "小鸟", digit.repeat(64));
        db.update("""
                INSERT INTO bird_binding(id,user_id,bird_id,nickname,adoption_name,created_at,hatched_at)
                VALUES(?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, id, user, id, "小鸟", "小鸟");
        return id;
    }

    private static void entry(JdbcTemplate db, String user, String role, String pet, String text) {
        String id = UUID.randomUUID().toString().replace("-", "");
        db.update("""
                INSERT INTO character_diary_entry(id,user_id,character_id,pet_id,diary_date,request_id,kind,body,created_at)
                VALUES(?,?,?,?,CURRENT_DATE,?,'bird_line',?,CURRENT_TIMESTAMP)
                """, id, user, role, pet, id.getBytes(java.nio.charset.StandardCharsets.US_ASCII), text);
    }

    private static String savedRole(JdbcTemplate db, String pet) {
        return db.queryForObject("SELECT diary_character_id FROM bird_binding WHERE id=?", String.class, pet);
    }
}
