package com.hongguo.drama.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 统一 REST 响应包装，显式暴露真值来源与条目数，便于 PASS 判据核验。 */
public class ApiResponse {
    private final boolean ok;
    private final int code;
    private final String message;
    private final Object data;
    private final int count;
    private final String source;

    private ApiResponse(boolean ok, int code, String message, Object data, int count, String source) {
        this.ok = ok;
        this.code = code;
        this.message = message;
        this.data = data;
        this.count = count;
        this.source = source;
    }

    public static ApiResponse success(Object data, int count, String source) {
        return new ApiResponse(true, 0, "ok", data, count, source);
    }

    public static ApiResponse error(int code, String message, String source) {
        return new ApiResponse(false, code, message, null, 0, source);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", ok);
        m.put("code", code);
        m.put("message", message);
        m.put("count", count);
        m.put("source", source);
        m.put("data", data);
        return m;
    }

    public static Map<String, Object> list(List<DramaItem> items, String source) {
        java.util.List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (DramaItem it : items) {
            out.add(it.toMap());
        }
        return success(out, out.size(), source).toMap();
    }
}
