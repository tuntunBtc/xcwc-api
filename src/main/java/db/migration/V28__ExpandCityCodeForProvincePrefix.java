package db.migration;

import com.yanji.BrandCityCodes;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Locale;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * 扩展 bird_city_code.code 与 bird.code_city 至 VARCHAR(12)，以支持「国标省级2位 + 市级2~3位」城市编码（如 ZJ-HZ、ZJ-HUZ），
 * 同时保留历史 HZ 行不变以确保已发行实体编码的外键兼容性。
 */
public class V28__ExpandCityCodeForProvincePrefix extends BaseJavaMigration {

    @Override
    public void migrate(Context context) throws Exception {
        Connection conn = context.getConnection();
        String product = conn.getMetaData().getDatabaseProductName();
        boolean isMySql = product != null && product.toLowerCase(Locale.ROOT).contains("mysql");

        if (isMySql) {
            boolean hasFk = false;
            try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.table_constraints "
                    + "WHERE constraint_schema = DATABASE() AND table_name = 'bird' "
                    + "AND constraint_name = 'bird_code_city_fk' AND constraint_type = 'FOREIGN KEY'")) {
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) hasFk = rs.getInt(1) > 0;
                }
            }
            try (Statement st = conn.createStatement()) {
                if (hasFk) {
                    st.execute("ALTER TABLE bird DROP FOREIGN KEY bird_code_city_fk");
                }
                st.execute("ALTER TABLE bird_city_code MODIFY COLUMN code VARCHAR(12) NOT NULL");
                st.execute("ALTER TABLE bird MODIFY COLUMN code_city VARCHAR(12) NULL");
                st.execute("ALTER TABLE bird ADD CONSTRAINT bird_code_city_fk FOREIGN KEY (code_city) REFERENCES bird_city_code(code)");
            }
        } else {
            try (Statement st = conn.createStatement()) {
                st.execute("ALTER TABLE bird_city_code ALTER COLUMN code VARCHAR(12) NOT NULL");
                st.execute("ALTER TABLE bird ALTER COLUMN code_city VARCHAR(12) NULL");
            }
        }

        try (PreparedStatement check = conn.prepareStatement(
                "SELECT COUNT(*) FROM bird_city_code WHERE code = ? OR city_key = ?");
             PreparedStatement insert = conn.prepareStatement(
                "INSERT INTO bird_city_code(code, city_key, name) VALUES (?, ?, ?)")) {
            for (String cityName : BrandCityCodes.allNames()) {
                String code = BrandCityCodes.code(cityName);
                String cityKey = code.toLowerCase(Locale.ROOT);
                check.setString(1, code);
                check.setString(2, cityKey);
                int exists = 0;
                try (ResultSet rs = check.executeQuery()) {
                    if (rs.next()) exists = rs.getInt(1);
                }
                if (exists == 0) {
                    insert.setString(1, code);
                    insert.setString(2, cityKey);
                    insert.setString(3, cityName);
                    insert.executeUpdate();
                }
            }
        }
    }
}
