package cn.chuangquan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Component
class WechatPhoneClient {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final ObjectMapper json;
    private final String appId;
    private final String appSecret;
    private String token;
    private Instant expiresAt = Instant.EPOCH;

    WechatPhoneClient(ObjectMapper json, @Value("${app.wechat.app-id}") String appId,
                      @Value("${app.wechat.app-secret}") String appSecret) {
        this.json = json;
        this.appId = appId;
        this.appSecret = appSecret;
    }

    String phone(String code) {
        String accessToken = token();
        JsonNode result = post("/wxa/business/getuserphonenumber?access_token=" + URLEncoder.encode(accessToken, StandardCharsets.UTF_8), Map.of("code", code));
        String phone = result.path("phone_info").path("purePhoneNumber").asText("");
        if (result.path("errcode").asInt(-1) != 0 || phone.isBlank()) {
            throw new ApiException(400, "请重新发起微信手机号授权");
        }
        return phone;
    }

    private synchronized String token() {
        if (Instant.now().isBefore(expiresAt)) {
            return token;
        }
        if (appId.isBlank() || appSecret.isBlank()) {
            throw new ApiException(503, "请完成小程序平台手机号服务配置");
        }
        JsonNode result = post("/cgi-bin/stable_token", Map.of("appid", appId, "secret", appSecret, "grant_type", "client_credential"));
        String next = result.path("access_token").asText("");
        if (next.isBlank()) {
            throw new ApiException(503, "微信授权服务暂缓响应，请稍后再试");
        }
        token = next;
        expiresAt = Instant.now().plusSeconds(Math.max(1, result.path("expires_in").asInt(1) - 120));
        return token;
    }

    private JsonNode post(String path, Map<String, String> fields) {
        try {
            var request = HttpRequest.newBuilder(URI.create("https://api.weixin.qq.com" + path))
                    .timeout(Duration.ofSeconds(6)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(fields))).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new ApiException(503, "微信授权服务暂缓响应，请稍后再试");
            }
            return json.readTree(response.body());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ApiException(503, "微信授权服务暂缓响应，请稍后再试");
        } catch (IOException error) {
            throw new ApiException(503, "微信授权服务暂缓响应，请稍后再试");
        }
    }
}
