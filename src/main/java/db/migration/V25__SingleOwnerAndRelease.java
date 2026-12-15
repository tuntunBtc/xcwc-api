package db.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Enforces single active owner per physical bird while retaining release history
 * for both MySQL 8.x and H2.
 */
public class V25__SingleOwnerAndRelease extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection conn = context.getConnection();
        String product = conn.getMetaData().getDatabaseProductName().toLowerCase();
        boolean isMySql = product.contains("mysql") || product.contains("mariadb");

        try (Statement st = conn.createStatement()) {
            // Abort before schema change if multi-owner data already exists.
            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM (SELECT bird_id FROM bird_binding GROUP BY bird_id HAVING COUNT(*) > 1) t")) {
                if (rs.next() && rs.getInt(1) > 0) {
                    throw new IllegalStateException(
                            "Cannot enable single-owner constraint: existing multi-owner bird_binding rows detected ("
                                    + rs.getInt(1) + ")");
                }
            }

            // Ensure user_id has its own non-unique index before dropping UNIQUE(user_id, bird_id).
            st.execute("CREATE INDEX ix_bird_binding_user ON bird_binding(user_id)");

            if (isMySql) {
                dropMySqlUserBirdUniqueIndex(conn, st);
            } else {
                dropH2UserBirdUniqueConstraint(conn, st);
            }

            st.execute("ALTER TABLE bird_binding ADD COLUMN released_at TIMESTAMP NULL");
            st.execute("ALTER TABLE bird_binding ADD COLUMN release_request_id VARCHAR(64) NULL");
            st.execute("ALTER TABLE bird_binding ADD COLUMN active_bird_id VARCHAR(32) NULL");

            st.execute("UPDATE bird_binding SET active_bird_id = bird_id WHERE released_at IS NULL");

            st.execute("CREATE UNIQUE INDEX uq_bird_binding_active_bird ON bird_binding(active_bird_id)");
            st.execute("CREATE UNIQUE INDEX uq_bird_binding_release_req ON bird_binding(user_id, release_request_id)");
            st.execute("CREATE INDEX ix_bird_binding_bird_history ON bird_binding(bird_id, created_at)");
        }
    }

    private void dropMySqlUserBirdUniqueIndex(Connection conn, Statement st) throws Exception {
        String sql = """
            SELECT INDEX_NAME
            FROM INFORMATION_SCHEMA.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'bird_binding'
              AND NON_UNIQUE = 0
              AND INDEX_NAME <> 'PRIMARY'
            GROUP BY INDEX_NAME
            HAVING GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) = 'user_id,bird_id'
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String indexName = rs.getString(1);
                st.execute("ALTER TABLE bird_binding DROP INDEX `" + indexName.replace("`", "``") + "`");
            }
        }
    }

    private void dropH2UserBirdUniqueConstraint(Connection conn, Statement st) throws Exception {
        String sql = """
            SELECT tc.CONSTRAINT_NAME
            FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS tc
            JOIN INFORMATION_SCHEMA.KEY_COLUMN_USAGE kcu
              ON tc.CONSTRAINT_SCHEMA = kcu.CONSTRAINT_SCHEMA
             AND tc.CONSTRAINT_NAME = kcu.CONSTRAINT_NAME
            WHERE UPPER(tc.TABLE_NAME) = 'BIRD_BINDING'
              AND tc.CONSTRAINT_TYPE = 'UNIQUE'
            GROUP BY tc.CONSTRAINT_NAME
            HAVING COUNT(*) = 2
               AND SUM(CASE WHEN UPPER(kcu.COLUMN_NAME) IN ('USER_ID', 'BIRD_ID') THEN 1 ELSE 0 END) = 2
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String constraintName = rs.getString(1);
                st.execute("ALTER TABLE bird_binding DROP CONSTRAINT \"" + constraintName.replace("\"", "\"\"") + "\"");
            }
        }
    }
}
