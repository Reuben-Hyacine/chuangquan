package cn.chuangquan;

import java.util.LinkedHashMap;
import java.util.Map;

public final class Api {
    private Api() {}

    public static Map<String, Object> ok(Object data) {
        return body(0, "操作成功", data);
    }

    public static Map<String, Object> body(int code, String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("msg", message);
        body.put("data", data);
        return body;
    }
}
