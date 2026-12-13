package cn.chuangquan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

record Input(Map<String, Object> fields) {
    String text(String key, int max, String label) {
        String value = optional(key, max, label);
        if (value.isEmpty()) {
            throw new ApiException(400, "请填写" + label);
        }
        return value;
    }

    String optional(String key, int max, String label) {
        Object value = fields.get(key);
        if (value == null) {
            return "";
        }
        if (!(value instanceof String text) || text.strip().length() > max) {
            throw new ApiException(400, "请填写 " + max + " 字以内的" + label);
        }
        return text.strip();
    }

    String choice(String key, Set<String> values, String label) {
        String value = text(key, 30, label);
        if (!values.contains(value)) {
            throw new ApiException(400, "请选择有效的" + label);
        }
        return value;
    }

    long id(String key, String label) {
        try {
            long value = new BigDecimal(String.valueOf(fields.get(key))).longValueExact();
            if (value > 0) {
                return value;
            }
        } catch (ArithmeticException | NumberFormatException ignored) {
            // 统一使用字段提示。
        }
        throw new ApiException(400, "请选择有效的" + label);
    }

    int integer(String key, int low, int high, String label) {
        try {
            int value = decimal(key, low, high, label).intValueExact();
            return value;
        } catch (ArithmeticException error) {
            throw new ApiException(400, "请为" + label + "填写整数");
        }
    }

    BigDecimal decimal(String key, double low, double high, String label) {
        try {
            BigDecimal value = new BigDecimal(String.valueOf(fields.get(key)));
            if (value.compareTo(BigDecimal.valueOf(low)) >= 0 && value.compareTo(BigDecimal.valueOf(high)) <= 0) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // 统一使用字段提示。
        }
        throw new ApiException(400, "请填写有效的" + label);
    }

    BigDecimal latitude() {
        return decimal("lat", -90, 90, "纬度");
    }

    BigDecimal longitude() {
        return decimal("lng", -180, 180, "经度");
    }

    LocalDateTime time(String key, String label, boolean required) {
        String value = optional(key, 30, label);
        if (value.isEmpty() && !required) {
            return null;
        }
        try {
            if (value.length() == 10 && !required) {
                return LocalDate.parse(value).atTime(23, 59, 59);
            }
            return LocalDateTime.parse(value.replace(' ', 'T'));
        } catch (DateTimeParseException error) {
            throw new ApiException(400, "请选择有效的" + label);
        }
    }

    List<String> files() {
        Object raw = fields.get("fileIds");
        if (!(raw instanceof List<?> files) || files.isEmpty() || files.size() > 9) {
            throw new ApiException(400, "请上传 1 至 9 张现场照片");
        }
        List<String> ids = new ArrayList<>(files.size());
        for (Object file : files) {
            if (!(file instanceof String id) || id.isBlank() || id.length() > 180 || ids.contains(id)) {
                throw new ApiException(400, "请上传有效的现场照片");
            }
            ids.add(id);
        }
        return ids;
    }
}
