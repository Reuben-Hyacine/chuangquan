package cn.chuangquan;

import cn.chuangquan.media.MediaAssets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 就地升级本地 H2 库：老库已存在 volunteer.user_id 唯一约束，报名也按 user_id 去重，
 * 这些约束会挡住“一个家庭账号下多个志愿者成员”。启动时先补列，再换成按成员维度的唯一约束。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class Migration implements ApplicationRunner {
    private final JdbcTemplate sql;

    Migration(JdbcTemplate sql) {
        this.sql = sql;
    }

    @Override
    public void run(ApplicationArguments args) {
        column("volunteer", "relation", "VARCHAR(20) NOT NULL DEFAULT '本人'");
        column("volunteer", "id_card_cipher", "VARCHAR(255)");
        column("volunteer", "id_card_masked", "VARCHAR(40)");
        column("volunteer", "id_card_hash", "VARCHAR(64)");
        column("volunteer", "birth_date", "DATE");
        column("volunteer", "gender", "VARCHAR(8)");
        column("volunteer", "avatar_file_id", "VARCHAR(180)");
        column("enrollment", "volunteer_id", "BIGINT");
        column("checkin", "volunteer_id", "BIGINT");
        column("point_log", "volunteer_id", "BIGINT");

        dropUniquesCovering("volunteer", "user_id");
        dropUniquesCovering("enrollment", "user_id");
        unique("enrollment", "uk_enrollment_member", "activity_id", "volunteer_id");
    }

    private void column(String table, String name, String definition) {
        if (!has("columns", table, name)) {
            sql.execute("ALTER TABLE " + table + " ADD COLUMN " + name + " " + definition);
        }
    }

    private boolean has(String view, String table, String name) {
        Number found = sql.queryForObject("""
                SELECT COUNT(*) FROM information_schema.%s
                 WHERE LOWER(table_schema)='public' AND LOWER(table_name)=? AND LOWER(column_name)=?
                """.formatted(view), Number.class, table, name);
        return found != null && found.longValue() > 0;
    }

    private Map<String, Set<String>> uniques(String table) {
        Map<String, Set<String>> found = new LinkedHashMap<>();
        sql.query("""
                SELECT tc.constraint_name AS name, k.column_name AS col
                  FROM information_schema.table_constraints tc
                  JOIN information_schema.key_column_usage k
                    ON k.constraint_name=tc.constraint_name AND k.table_name=tc.table_name
                   AND k.constraint_schema=tc.constraint_schema
                 WHERE LOWER(tc.table_schema)='public' AND LOWER(tc.table_name)=? AND tc.constraint_type='UNIQUE'
                """, rs -> {
            String name = rs.getString("name");
            found.computeIfAbsent(name, key -> new LinkedHashSet<>()).add(rs.getString("col").toLowerCase(Locale.ROOT));
        }, table);
        return found;
    }

    private void dropUniquesCovering(String table, String column) {
        uniques(table).forEach((name, columns) -> {
            if (columns.contains(column)) {
                sql.execute("ALTER TABLE " + table + " DROP CONSTRAINT \"" + name.replace("\"", "\"\"") + "\"");
            }
        });
    }

    private void unique(String table, String name, String... columns) {
        Set<String> wanted = new LinkedHashSet<>();
        for (String column : columns) {
            wanted.add(column.toLowerCase(Locale.ROOT));
        }
        boolean exists = uniques(table).values().stream().anyMatch(wanted::equals);
        if (!exists) {
            sql.execute("ALTER TABLE " + table + " ADD CONSTRAINT " + name + " UNIQUE (" + String.join(", ", columns) + ")");
        }
    }
}
