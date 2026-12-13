package cn.chuangquan;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
class Db {
    static final ZoneId CHINA = ZoneId.of("Asia/Shanghai");
    final JdbcTemplate sql;

    Db(JdbcTemplate sql) {
        this.sql = sql;
    }

    static LocalDateTime now() {
        return LocalDateTime.now(CHINA).withNano(0);
    }

    List<Map<String, Object>> list(String query, Object... args) {
        return sql.query(query, (rs, index) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            var fields = rs.getMetaData();
            for (int column = 1; column <= fields.getColumnCount(); column++) {
                String name = camelCase(fields.getColumnLabel(column));
                Object value = rs.getObject(column);
                if (value instanceof Timestamp time) {
                    value = time.toLocalDateTime();
                }
                row.put(name, value);
            }
            return row;
        }, args);
    }

    Map<String, Object> find(String query, Object... args) {
        List<Map<String, Object>> matches = list(query, args);
        return matches.isEmpty() ? null : matches.get(0);
    }

    Map<String, Object> require(String query, Object... args) {
        Map<String, Object> record = find(query, args);
        if (record == null) {
            throw new ApiException(404, "请选择有效记录");
        }
        return record;
    }

    long total(String query, Object... args) {
        Number value = sql.queryForObject(query, Number.class, args);
        return value == null ? 0 : value.longValue();
    }

    long insert(String statement, Object... args) {
        var key = new GeneratedKeyHolder();
        sql.update(connection -> {
            var command = connection.prepareStatement(statement, new String[]{"id"});
            for (int index = 0; index < args.length; index++) {
                command.setObject(index + 1, args[index]);
            }
            return command;
        }, key);
        return java.util.Objects.requireNonNull(key.getKey()).longValue();
    }

    void update(String statement, Object... args) {
        sql.update(statement, args);
    }

    void audit(long adminId, String action, Long targetId) {
        update("INSERT INTO audit_log (admin_id, action, target_id, created_at) VALUES (?,?,?,?)", adminId, action, targetId, now());
    }

    static long number(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).longValue();
    }

    static LocalDateTime time(Map<String, Object> row, String key) {
        return (LocalDateTime) row.get(key);
    }

    private static String camelCase(String name) {
        String[] parts = name.toLowerCase(Locale.ROOT).split("_");
        var output = new StringBuilder(parts[0]);
        for (int index = 1; index < parts.length; index++) {
            String part = parts[index];
            if (!part.isEmpty()) {
                output.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return output.toString();
    }
}
