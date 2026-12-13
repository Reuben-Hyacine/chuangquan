package cn.chuangquan;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 18 位居民身份证号校验与派生信息（出生日期、性别）。
 * 号码本身不落明文，只保存 AES-GCM 密文、掩码和用于查重的 HMAC 指纹。
 */
record RealName(String idCard, LocalDate birthDate, String gender) {
    private static final int[] WEIGHTS = {7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2};
    private static final char[] CHECKSUM = {'1', '0', 'X', '9', '8', '7', '6', '5', '4', '3', '2'};

    static RealName parse(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase();
        if (!value.matches("\\d{17}[0-9X]")) {
            throw new ApiException(400, "请填写 18 位居民身份证号");
        }
        int sum = 0;
        for (int index = 0; index < 17; index++) {
            sum += (value.charAt(index) - '0') * WEIGHTS[index];
        }
        if (CHECKSUM[sum % 11] != value.charAt(17)) {
            throw new ApiException(400, "身份证号校验未通过，请核对后重新填写");
        }
        LocalDate birth;
        try {
            birth = LocalDate.parse(value.substring(6, 14), DateTimeFormatter.BASIC_ISO_DATE);
        } catch (DateTimeParseException error) {
            throw new ApiException(400, "身份证号中的出生日期无效");
        }
        if (birth.isBefore(LocalDate.of(1900, 1, 1)) || birth.isAfter(LocalDate.now())) {
            throw new ApiException(400, "身份证号中的出生日期无效");
        }
        String gender = (value.charAt(16) - '0') % 2 == 1 ? "男" : "女";
        return new RealName(value, birth, gender);
    }

    static String mask(String idCard) {
        return idCard.substring(0, 4) + "**********" + idCard.substring(14);
    }
}
