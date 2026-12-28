package com.hongguo.drama.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.config.DeviceProfileRegistry;
import com.hongguo.drama.config.DeviceProfileService;
import com.hongguo.drama.sign.PureMetasecV5Signer;
import org.apache.commons.codec.digest.DigestUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * 红果 API 统一网关客户端：设备同源 query → 请求头 → 纯算法 V5 签名 → HTTP → 风控/错误码识别。
 */
@Service
public class HongguoApiClient {

    private static final Logger log = LoggerFactory.getLogger(HongguoApiClient.class);

    private final DeviceProfileService profile;
    private final DeviceProfileRegistry registry;
    private final PureMetasecV5Signer signer;
    private final LoginService login;
    private final RateLimiter limiter;

    @Value("${hongguo.max-retries:3}")
    private int maxRetries;
    @Value("${hongguo.gzip-body:true}")
    private boolean gzipBody;

    public HongguoApiClient(DeviceProfileService profile, DeviceProfileRegistry registry,
                            PureMetasecV5Signer signer, LoginService login, RateLimiter limiter) {
        this.profile = profile;
        this.registry = registry;
        this.signer = signer;
        this.login = login;
        this.limiter = limiter;
    }

    public String buildUrl(String path, Map<String, String> extraQuery) {
        String rticket = String.valueOf(System.currentTimeMillis());
        StringBuilder sb = new StringBuilder("https://").append(profile.getApiHost()).append(path).append('?');
        String raw = profile.getBaseQueryRaw();
        if (raw != null) {
            // 真机顺序：业务参数在前，设备公共参数在后；保持空值占位 '&&' 与 '+' 空格编码
            boolean first = true;
            if (extraQuery != null) {
                for (Map.Entry<String, String> e : extraQuery.entrySet()) {
                    if (e.getValue() == null) {
                        continue;
                    }
                    if (!first) {
                        sb.append('&');
                    }
                    first = false;
                    sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
                }
            }
            if (!first) {
                sb.append('&');
            }
            sb.append(raw.replaceAll("_rticket=\\d+", "_rticket=" + rticket));
            return sb.toString();
        }
        Map<String, String> q = new LinkedHashMap<>(profile.getBaseQuery());
        if (extraQuery != null) {
            q.putAll(extraQuery);
        }
        q.put("_rticket", rticket);
        boolean first = true;
        for (Map.Entry<String, String> e : q.entrySet()) {
            if (e.getValue() == null || e.getValue().isEmpty()) {
                continue;
            }
            if (!first) {
                sb.append('&');
            }
            first = false;
            sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        }
        return sb.toString();
    }

    /** 与 Android URLEncoder.encode(s, "UTF-8") 一致（空格为 '+'，'*' 不转义）。 */
    private static String encode(String s) {
        StringBuilder out = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '*') {
                out.append((char) c);
            } else if (c == ' ') {
                out.append('+');
            } else {
                out.append('%').append(String.format("%02X", c));
            }
        }
        return out.toString();
    }

    public JSONObject api(String method, String path, JSONObject body) {
        return api(method, path, body, null, true);
    }

    public JSONObject api(String method, String path, JSONObject body, Map<String, String> extraQuery, boolean signed) {
        Exception last = null;
        for (int attempt = 0; attempt < Math.max(1, maxRetries); attempt++) {
            try {
                limiter.acquire();
                registry.rotateIfNeeded();
                String url = buildUrl(path, extraQuery);
                byte[] payload = encodeBody(body);
                Map<String, String> headers = buildHeaders(payload, path);
                if (path != null && path.contains("suggest")) {
                    log.debug("SUGGEST_REQ url={} headers={}", url, headers);
                }
                if (signed) {
                    PureMetasecV5Signer.Signed sig = signer.sign(url, payload);
                    url = sig.url;
                    headers.putAll(sig.headers);
                }
                // OkHttp BridgeInterceptor 在安全头计算之后才追加 content-type
                Map<String, String> wire = new LinkedHashMap<>(headers);
                if (payload != null && !wire.containsKey("content-type")) {
                    wire.put("content-type", "application/json; charset=utf-8");
                }
                String resp = request(method, url, wire, payload);
                if (resp == null || resp.trim().isEmpty()) {
                    throw new ApiException(-1, "网关静默拦截：空响应（签名或身份未通过）");
                }
                JSONObject json;
                try {
                    json = JSON.parseObject(resp);
                } catch (Exception e) {
                    throw new ApiException(-2, "非 JSON 响应: " + resp.substring(0, Math.min(160, resp.length())));
                }
                if (json == null) {
                    throw new ApiException(-3, "JSON 解析为空");
                }
                int code = json.getIntValue("code");
                if (code != 0) {
                    registry.recordFailure();
                    String msg = json.getString("message");
                    if (msg == null) {
                        msg = json.getString("msg");
                    }
                    throw new ApiException(code, msg);
                }
                registry.recordSuccess();
                return json;
            } catch (ApiException e) {
                last = e;
                if (e.isAuthExpired()) {
                    profile.reload();
                    login.onAuthExpired();
                }
                log.warn("[{} {}] code={} message={} (attempt {}/{})", method, path, e.code, e.getMessage(),
                        attempt + 1, maxRetries);
                if (attempt + 1 >= maxRetries) {
                    break;
                }
            } catch (Exception e) {
                last = e;
                log.warn("[{} {}] 网络/签名异常 {} (attempt {}/{})", method, path, e.getMessage(),
                        attempt + 1, maxRetries);
                if (attempt + 1 >= maxRetries) {
                    break;
                }
            }
            try {
                Thread.sleep(500L * (attempt + 1) + ThreadLocalRandom.current().nextInt(300));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException("红果 API 调用失败 [" + method + " " + path + "]: "
                + (last == null ? "unknown" : last.getMessage()), last);
    }

    private byte[] encodeBody(JSONObject body) throws Exception {
        if (body == null) {
            return null;
        }
        byte[] raw = body.toJSONString().getBytes(StandardCharsets.UTF_8);
        if (!gzipBody) {
            return raw;
        }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(bo)) {
            gz.write(raw);
        }
        return bo.toByteArray();
    }

    private Map<String, String> buildHeaders(byte[] payload, String path) {
        Map<String, String> h = new LinkedHashMap<>();
        login.apply(h, path);
        for (Map.Entry<String, String> e : profile.getSessionHeaders().entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) {
                h.put(e.getKey(), e.getValue());
            }
        }
        long now = System.currentTimeMillis();
        h.put("accept", "application/json; charset=utf-8,application/x-protobuf");
        h.put("accept-encoding", "gzip");
        h.put("x-ss-req-ticket", String.valueOf(now));
        h.put("x-reading-request", now + "-" + ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE));
        if (payload != null) {
            if (gzipBody) {
                h.put("content-encoding", "gzip");
            }
            // x-ss-stub 与真机对齐后确认；当前按实际发送字节 MD5 大写
            h.put("x-ss-stub", DigestUtils.md5Hex(payload).toUpperCase());
        }
        return h;
    }

    private static String request(String method, String url, Map<String, String> headers, byte[] data) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestMethod(method);
        for (Map.Entry<String, String> e : headers.entrySet()) {
            conn.setRequestProperty(e.getKey(), e.getValue());
        }
        if (data != null) {
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(data.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(data);
            }
        }
        int status = conn.getResponseCode();
        InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (is == null) {
            conn.disconnect();
            throw new ApiException(status, "HTTP " + status + " 且无响应体");
        }
        String enc = conn.getContentEncoding();
        try (InputStream raw = ("gzip".equalsIgnoreCase(enc) ? new GZIPInputStream(is) : is)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = raw.read(buf)) > 0) {
                bo.write(buf, 0, n);
            }
            String out = new String(bo.toByteArray(), StandardCharsets.UTF_8);
            if (status >= 400) {
                throw new ApiException(status, "HTTP " + status + ": " + out.substring(0, Math.min(200, out.length())));
            }
            return out;
        } finally {
            conn.disconnect();
        }
    }

    public static class ApiException extends RuntimeException {
        final int code;

        ApiException(int code, String message) {
            super("code=" + code + " " + message);
            this.code = code;
        }

        boolean isAuthExpired() {
            String m = String.valueOf(getMessage()).toUpperCase();
            return m.contains("AUTH") || m.contains("TOKEN") || m.contains("EXPIRED") || m.contains("LOGIN");
        }
    }
}
