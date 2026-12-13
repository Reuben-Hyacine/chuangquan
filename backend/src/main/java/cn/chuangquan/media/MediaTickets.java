package cn.chuangquan.media;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

@Component
class MediaTickets {
    private static final Duration VALID_FOR = Duration.ofMinutes(5);
    private final SecretKeySpec key;

    MediaTickets(@Value("${CQ_MEDIA_SIGNING_KEY:}") String sharedKey,
                 @Value("${app.auth.mode}") String authMode) {
        byte[] bytes = sharedKey.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            if ("cloud".equals(authMode)) {
                throw new IllegalArgumentException("请配置至少 32 字节的 CQ_MEDIA_SIGNING_KEY");
            }
            bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
        }
        key = new SecretKeySpec(bytes, "HmacSHA256");
    }

    String issue(String action, String fileId, long ownerId) {
        long expiresAt = Instant.now().plus(VALID_FOR).getEpochSecond();
        String payload = encode((action + ":" + fileId + ":" + ownerId + ":" + expiresAt)
                .getBytes(StandardCharsets.UTF_8));
        return payload + "." + encode(signature(payload));
    }

    Ticket read(String token, String action) {
        if (token == null || token.length() > 256) {
            throw expired();
        }
        try {
            String[] pieces = token.split("\\.", -1);
            if (pieces.length != 2 || !MessageDigest.isEqual(signature(pieces[0]), decode(pieces[1]))) {
                throw expired();
            }
            String[] fields = new String(decode(pieces[0]), StandardCharsets.UTF_8).split(":", -1);
            if (fields.length != 4 || !action.equals(fields[0])
                    || Instant.now().getEpochSecond() >= Long.parseLong(fields[3])) {
                throw expired();
            }
            return new Ticket(fields[1], Long.parseLong(fields[2]));
        } catch (IllegalArgumentException invalid) {
            throw expired();
        }
    }

    private byte[] signature(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(payload.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("图片签名初始化异常", failure);
        }
    }

    private static ResponseStatusException expired() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "请刷新图片链接后重试");
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] decode(String value) {
        return Base64.getUrlDecoder().decode(value);
    }

    record Ticket(String fileId, long ownerId) { }
}
