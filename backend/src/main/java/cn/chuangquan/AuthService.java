package cn.chuangquan;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

@Service
public class AuthService {
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final long SIGN_IN_WINDOW_SECONDS = 300;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, FailureWindow> failedLogins = new HashMap<>();
    private final Db db;
    private final ObjectMapper json;
    private final WechatPhoneClient wechat;
    private final String mode;
    private final String scope;
    private final boolean trialDemoPhone;
    private final SecretKeySpec signingKey;
    private final SecretKeySpec phoneKey;

    AuthService(Db db, ObjectMapper json, WechatPhoneClient wechat,
                @Value("${app.auth.mode}") String mode, @Value("${app.scope}") String scope,
                @Value("${app.auth.trial-demo-phone}") boolean trialDemoPhone,
                @Value("${spring.datasource.url}") String databaseUrl,
                @Value("${app.auth.secret}") String sessionSecret, @Value("${app.auth.phone-secret}") String phoneSecret) {
        if (!Set.of("local", "cloud").contains(mode) || !Set.of("all", "app", "admin").contains(scope)) {
            throw new IllegalStateException("请配置应用接口范围和认证模式");
        }
        if ("cloud".equals(mode) && ("all".equals(scope) || sessionSecret.length() < 32 || phoneSecret.length() < 32
                || sessionSecret.startsWith("local-demo-") || phoneSecret.startsWith("local-demo-") || sessionSecret.equals(phoneSecret))) {
            throw new IllegalStateException("请为云环境设置独立接口范围和独立密钥");
        }
        if ("cloud".equals(mode) && !databaseUrl.startsWith("jdbc:mysql:")) {
            throw new IllegalStateException("请为云环境配置共享 MySQL 数据库");
        }
        this.db = db;
        this.json = json;
        this.wechat = wechat;
        this.mode = mode;
        this.scope = scope;
        this.trialDemoPhone = trialDemoPhone;
        this.signingKey = new SecretKeySpec(digest(sessionSecret), "HmacSHA256");
        this.phoneKey = new SecretKeySpec(digest(phoneSecret), "AES");
    }

    public long appUser(HttpServletRequest request) {
        requireScope("app");
        String identity;
        if ("local".equals(mode)) {
            String user = request.getHeader("X-Dev-User");
            if (user == null || user.isBlank()) {
                user = "resident";
            }
            if (!Set.of("resident", "volunteer", "fresh").contains(user)) {
                throw new ApiException(401, "请选择本地体验账号");
            }
            identity = "demo:" + user;
        } else {
            String openId = request.getHeader("X-WX-OPENID");
            if (openId == null || !openId.matches("[a-zA-Z0-9_-]{8,128}")) {
                throw new ApiException(401, "请通过微信打开小程序");
            }
            identity = "wx:" + openId;
        }
        Map<String, Object> current = db.find("SELECT id FROM app_user WHERE identity_key=?", identity);
        if (current != null) {
            return Db.number(current, "id");
        }
        try {
            return db.insert("INSERT INTO app_user (identity_key, display_name, role) VALUES (?,?,?)",
                    identity, "居民用户", "RESIDENT");
        } catch (DuplicateKeyException error) {
            return Db.number(db.require("SELECT id FROM app_user WHERE identity_key=?", identity), "id");
        }
    }

    public long adminUser(HttpServletRequest request) {
        return Db.number(admin(request), "id");
    }

    public long adminWrite(HttpServletRequest request) {
        Map<String, Object> admin = admin(request);
        if (!"ADMIN".equals(admin.get("role"))) {
            throw new ApiException(403, "请使用街道管理员账号办理此操作");
        }
        return Db.number(admin, "id");
    }

    Map<String, Object> login(HttpServletRequest request, Input body) {
        requireScope("admin");
        String user = body.text("username", 80, "用户名");
        String password = body.text("password", 72, "密码");
        String group = request.getRemoteAddr();
        long now = Instant.now().getEpochSecond();
        checkLoginLimit(group, now);
        Map<String, Object> account = db.find("SELECT id, username, password_hash, role FROM admin_user WHERE username=? AND active=TRUE", user);
        if (account == null || !passwords.matches(password, (String) account.get("passwordHash"))) {
            recordLoginFailure(group, now);
            throw new ApiException(401, "请核对后台账号和密码");
        }
        long id = Db.number(account, "id");
        String token = issue(id, now + 8 * 60 * 60);
        db.audit(id, "SIGN_IN", id);
        return Map.of("token", token, "username", account.get("username"), "role", account.get("role"));
    }

    String passwordHash(String password) {
        return passwords.encode(password);
    }

    /** 体验版允许演示免核身，正式云环境必须走真实核身。 */
    boolean trialMode() {
        return trialDemoPhone;
    }

    Map<String, Object> profile(long id) {
        Map<String, Object> row = db.require("SELECT id, display_name, role, phone_masked FROM app_user WHERE id=?", id);
        row.put("phoneBound", row.remove("phoneMasked") != null);
        row.put("phoneBindingMode", "local".equals(mode) ? "LOCAL" : trialDemoPhone ? "DEMO" : "WECHAT");
        return row;
    }

    Map<String, Object> bindPhone(long id, Input body) {
        String phone;
        if ("cloud".equals(mode) && trialDemoPhone) {
            phone = body.text("phone", 11, "体验手机号");
            if (!phone.matches("199000000(?:0[1-9]|[1-9][0-9])")) {
                throw new ApiException(400, "请填写 19900000001 至 19900000099 的体验手机号");
            }
        } else if ("cloud".equals(mode)) {
            phone = wechat.phone(body.text("code", 256, "微信授权凭证"));
        } else {
            phone = body.text("phone", 11, "手机号");
        }
        if (!phone.matches("1[3-9][0-9]{9}")) {
            throw new ApiException(400, "请填写有效的中国大陆手机号");
        }
        db.update("UPDATE app_user SET phone_cipher=?,phone_masked=? WHERE id=?", sealPhone(phone), mask(phone), id);
        return profile(id);
    }

    String sealPhone(String phone) {
        return seal(phone);
    }

    String seal(String value) {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        try {
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, phoneKey, new GCMParameterSpec(128, nonce));
            byte[] sealed = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return ENCODER.encodeToString(ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed).array());
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException(error);
        }
    }

    String open(String sealedValue) {
        try {
            byte[] raw = Base64.getUrlDecoder().decode(sealedValue);
            byte[] nonce = new byte[12];
            System.arraycopy(raw, 0, nonce, 0, nonce.length);
            var cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, phoneKey, new GCMParameterSpec(128, nonce));
            byte[] plain = cipher.doFinal(raw, nonce.length, raw.length - nonce.length);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            throw new IllegalStateException("实名信息解密失败", error);
        }
    }

    String fingerprint(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(phoneKey.getEncoded(), "HmacSHA256"));
            byte[] digest = mac.doFinal(("member:" + value).getBytes(StandardCharsets.UTF_8));
            var hex = new StringBuilder(digest.length * 2);
            for (byte part : digest) {
                hex.append(Character.forDigit((part >> 4) & 0xF, 16)).append(Character.forDigit(part & 0xF, 16));
            }
            return hex.toString();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException(error);
        }
    }

    static String mask(String phone) {
        return phone.substring(0, 3) + "****" + phone.substring(7);
    }

    private Map<String, Object> admin(HttpServletRequest request) {
        requireScope("admin");
        String bearer = request.getHeader("Authorization");
        if (bearer == null || !bearer.startsWith("Bearer ") || bearer.length() > 700) {
            throw new ApiException(401, "请登录街道管理后台");
        }
        long id = readId(bearer.substring(7));
        Map<String, Object> account = db.find("SELECT id, role FROM admin_user WHERE id=? AND active=TRUE", id);
        if (account == null) {
            throw new ApiException(401, "请使用已启用的后台账号登录");
        }
        return account;
    }

    private void requireScope(String desired) {
        if (!desired.equals(scope) && !"all".equals(scope)) {
            throw new ApiException(404, "请检查服务访问地址");
        }
    }

    private String issue(long id, long expireAt) {
        try {
            String header = ENCODER.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
            String payload = ENCODER.encodeToString(json.writeValueAsBytes(Map.of("sub", String.valueOf(id), "exp", expireAt, "aud", "chuangquan-admin")));
            String unsigned = header + "." + payload;
            return unsigned + "." + ENCODER.encodeToString(signature(unsigned));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private long readId(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length == 3 && MessageDigest.isEqual(signature(parts[0] + "." + parts[1]), Base64.getUrlDecoder().decode(parts[2]))) {
                Map<String, Object> claims = json.readValue(Base64.getUrlDecoder().decode(parts[1]), new TypeReference<>() {});
                if ("chuangquan-admin".equals(claims.get("aud")) && ((Number) claims.get("exp")).longValue() > Instant.now().getEpochSecond()) {
                    return Long.parseLong((String) claims.get("sub"));
                }
            }
        } catch (Exception ignored) {
            // 统一使用登录提示。
        }
        throw new ApiException(401, "登录凭证已过期或失效，请重新登录");
    }

    private byte[] signature(String value) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(signingKey);
        return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] digest(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException(error);
        }
    }

    private synchronized void checkLoginLimit(String group, long now) {
        failedLogins.values().removeIf(window -> window.until() <= now);
        FailureWindow current = failedLogins.get(group);
        if ((current != null && current.attempts() >= 8) || failedLogins.size() >= 512) {
            throw new ApiException(429, "登录尝试较多，请稍后再试");
        }
    }

    private synchronized void recordLoginFailure(String group, long now) {
        FailureWindow previous = failedLogins.get(group);
        failedLogins.put(group, previous == null ? new FailureWindow(1, now + SIGN_IN_WINDOW_SECONDS)
                : new FailureWindow(previous.attempts() + 1, previous.until()));
    }

    private record FailureWindow(int attempts, long until) {}
}
