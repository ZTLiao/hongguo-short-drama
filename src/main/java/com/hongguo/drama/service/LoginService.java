package com.hongguo.drama.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.config.DeviceProfileRegistry;
import com.hongguo.drama.config.DeviceProfileService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 红果登录闭环：短信验证码登录（/passport/mobile/send_code/ → /passport/mobile/sms_login/）
 * + BYO 凭据导入 + 持久化 + 过期自动失效/刷新 + 按路径携带登录态。
 *
 * <p>仅对自有手机号与自有设备执行登录；不绕过官方验证码或风控。
 */
@Service
public class LoginService {

    private static final Logger log = LoggerFactory.getLogger(LoginService.class);
    private static final Path FILE = Paths.get("config/login.json");
    /** passport 独立域名：真机 7.4.9.32 短信登录走 security.snssdk.com（不是业务 apiHost）。 */
    private static final String PASSPORT_HOST = "security.snssdk.com";
    private static final String SEND_CODE_PATH = "/passport/mobile/send_code/v1/";
    private static final String SMS_LOGIN_PATH = "/passport/mobile/sms_login/";
    /** 登录态附加路径前缀：搜索 / 书城（榜单·推荐）+ 登录后专属（个人中心·追更·历史）。 */
    private static final String[] LOGIN_PREFIXES = {
            "/reading/bookapi/search/",
            "/reading/bookapi/bookmall/",
            "/reading/bookapi/read_history/",
            "/reading/bookapi/bookshelf/",
            "/reading/user/",
            "/reading/ugc/person/",
            "/novel/commentapi/user/"
    };
    private static final long TICKET_TTL_MS = 10 * 60 * 1000L;
    private static final long DEFAULT_SESSION_TTL_MS = 30L * 24 * 3600 * 1000;
    private static final Pattern MOBILE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");

    @Autowired(required = false)
    private DeviceProfileService profile;
    @Autowired(required = false)
    private DeviceProfileRegistry registry;
    @Autowired(required = false)
    private com.hongguo.drama.sign.PureMetasecV5Signer signer;

    private volatile JSONObject state = new JSONObject(true);
    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();

    private static final class Ticket {
        final String value;
        final long createdAt;

        Ticket(String value) {
            this.value = value;
            this.createdAt = System.currentTimeMillis();
        }

        boolean valid() {
            return value != null && !value.isEmpty()
                    && System.currentTimeMillis() - createdAt < TICKET_TTL_MS;
        }
    }

    public LoginService() {
        reload();
    }

    public synchronized void reload() {
        try {
            if (Files.exists(FILE)) {
                JSONObject o = JSON.parseObject(new String(Files.readAllBytes(FILE), StandardCharsets.UTF_8));
                state = o == null ? new JSONObject(true) : o;
            } else {
                state = new JSONObject(true);
            }
        } catch (Exception e) {
            log.warn("读取登录态失败：{}", e.getMessage());
            state = new JSONObject(true);
        }
    }

    public boolean isLoggedIn() {
        JSONObject s = state;
        String cookie = s.getString("cookie");
        String token = s.getString("x-tt-token");
        long expires = s.getLongValue("expiresAt");
        if ((cookie == null || cookie.isEmpty()) && (token == null || token.isEmpty())) {
            return false;
        }
        if (expires > 0 && System.currentTimeMillis() > expires) {
            log.info("登录态已过期，自动失效");
            clear();
            return false;
        }
        return true;
    }

    /** 仅对搜索 / 推荐 / 榜单与登录后专属（个人中心 / 追更 / 历史）路径附加登录态；播放接口保持游客态。 */
    public void apply(Map<String, String> headers, String path) {
        if (path == null || !isLoggedIn()) {
            return;
        }
        boolean matched = false;
        for (String prefix : LOGIN_PREFIXES) {
            if (path.startsWith(prefix)) {
                matched = true;
                break;
            }
        }
        if (!matched) {
            return;
        }
        JSONObject s = state;
        String cookie = s.getString("cookie");
        String token = s.getString("x-tt-token");
        if (cookie != null && !cookie.isEmpty()) {
            headers.put("cookie", cookie);
        }
        if (token != null && !token.isEmpty()) {
            headers.put("x-tt-token", token);
        }
    }

    /** 第一步：向红果 passport 请求短信验证码，并保存 mobile_ticket。 */
    public synchronized Map<String, Object> sendSmsCode(String mobile) {
        String phone = validateMobile(mobile);
        Map<String, String> form = new LinkedHashMap<>();
        // 真机 7.4.9.32 passport SDK（lj1/g.o）：mobile/type/unbind_exist 做 XOR(5) 十六进制编码，mix_mode=1
        form.put("mobile", xorHex(phone));
        form.put("type", xorHex("1"));
        form.put("unbind_exist", xorHex("0"));
        form.put("mix_mode", "1");
        // 真机实测（2026-12-28）：check_register=0 才是「短信验证码登录」；=1 会走「换绑手机号」分支并报 1001
        form.put("check_register", "0");
        form.put("auto_read", "0");
        PassportResponse resp = postPassport(SEND_CODE_PATH, form, null);
        JSONObject data = resp.data;
        int code = data == null ? -1 : data.getIntValue("error_code");
        String desc = data == null ? resp.raw : data.getString("description");
        if (code == 0) {
            String ticket = data.getString("mobile_ticket");
            if (ticket != null && !ticket.isEmpty()) {
                tickets.put(phone, new Ticket(ticket));
            }
            log.info("短信验证码已发送 mobile={} ticketPresent={}", maskMobile(phone), ticket != null);
        } else {
            log.warn("短信验证码发送失败 mobile={} code={} desc={} http={} rawLen={} rawHead={}", maskMobile(phone),
                    code, desc, resp.status, resp.raw == null ? 0 : resp.raw.length(),
                    resp.raw == null ? "" : resp.raw.substring(0, Math.min(260, resp.raw.length())));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", code == 0);
        out.put("step", "send-code");
        out.put("code", code);
        out.put("description", desc);
        out.put("mobileTicketReady", code == 0 && tickets.containsKey(phone));
        return out;
    }

    /** 第二步：提交短信验证码完成登录，提取 cookie / x-tt-token / uid 并持久化。 */
    public synchronized Map<String, Object> loginBySms(String mobile, String smsCode, String mobileTicket) {
        String phone = validateMobile(mobile);
        String code = smsCode == null ? "" : smsCode.trim();
        if (!code.matches("\\d{4,8}")) {
            throw new IllegalArgumentException("请输入 4–8 位数字短信验证码");
        }
        Ticket cached = tickets.get(phone);
        String ticket = mobileTicket != null && !mobileTicket.isEmpty()
                ? mobileTicket.trim() : (cached != null && cached.valid() ? cached.value : null);
        if (ticket == null) {
            throw new IllegalStateException("缺少 mobile_ticket，请先调用 /api/login/sms/send");
        }
        Map<String, String> form = new LinkedHashMap<>();
        // 真机 passport SDK（com.bytedance.sdk.account.impl.c.i）：mobile/code 做 XOR(5) 十六进制编码，mix_mode=1
        form.put("mobile", xorHex(phone));
        form.put("code", xorHex(code));
        form.put("mix_mode", "1");
        form.put("captcha", ticket);
        PassportResponse resp = postPassport(SMS_LOGIN_PATH, form, loginCookieHeader());
        JSONObject data = resp.data;
        int err = data == null ? -1 : data.getIntValue("error_code");
        if (err != 0 || resp.status >= 400) {
            log.warn("短信登录失败 mobile={} code={} desc={}", maskMobile(phone), err,
                    data == null ? resp.raw : data.getString("description"));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("step", "sms-login");
            out.put("code", err);
            out.put("description", data == null ? resp.raw : data.getString("description"));
            out.put("loggedIn", isLoggedIn());
            return out;
        }
        String cookie = buildCookie(resp, data);
        String token = firstNonEmpty(data.getString("x-tt-token"), data.getString("xtt_token"),
                resp.header("x-tt-token"), extractCookie(resp, "sid_tt"));
        String uid = firstNonEmpty(data.getString("uid"), extractCookie(resp, "uid_tt"), "");
        if (cookie == null || cookie.isEmpty()) {
            cookie = firstNonEmpty(data.getString("sessionid"), data.getString("session_id"),
                    extractCookie(resp, "sessionid"), "");
        }
        if (cookie.isEmpty() && (token == null || token.isEmpty())) {
            throw new IllegalStateException("上游登录成功但未返回 cookie / x-tt-token");
        }
        JSONObject next = new JSONObject(true);
        if (!cookie.isEmpty()) next.put("cookie", cookie);
        if (token != null && !token.isEmpty()) next.put("x-tt-token", token);
        if (!uid.isEmpty()) next.put("uid", uid);
        next.put("mobile", maskMobile(phone));
        next.put("expiresAt", System.currentTimeMillis() + DEFAULT_SESSION_TTL_MS);
        next.put("updatedAt", System.currentTimeMillis());
        next.put("source", "sms-login");
        persist(next);
        tickets.remove(phone);
        log.info("短信登录成功 uid={} cookieLen={}", uid, cookie.length());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("step", "sms-login");
        out.put("code", 0);
        out.put("login", status());
        return out;
    }

    /** 上游鉴权失败回调：尝试刷新，否则失效并提示重新登录。 */
    public synchronized void onAuthExpired() {
        JSONObject s = state;
        if (!isLoggedIn()) {
            return;
        }
        String refreshToken = s.getString("refreshToken");
        if (refreshToken != null && !refreshToken.isEmpty()) {
            log.info("检测到登录态失效，尝试刷新");
            if (refresh(refreshToken)) {
                return;
            }
        }
        log.warn("登录态失效且无法自动刷新（需重新短信登录或导入凭据），已切换游客态");
        clear();
    }

    /** 主动刷新登录态；无 refreshToken 时返回 needsReauth=true。 */
    public synchronized Map<String, Object> refresh() {
        JSONObject s = state;
        String refreshToken = s.getString("refreshToken");
        if (refreshToken != null && !refreshToken.isEmpty() && refresh(refreshToken)) {
            return status();
        }
        Map<String, Object> out = status();
        out.put("needsReauth", isLoggedIn() ? false : true);
        out.put("note", "upstream refresh token unavailable; use /api/login/sms/send or /api/login");
        return out;
    }

    private boolean refresh(String refreshToken) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("refresh_token", refreshToken);
        PassportResponse resp = postPassport("/passport/mobile/token/refresh/", form, loginCookieHeader());
        JSONObject data = resp.data;
        if (data == null || data.getIntValue("error_code") != 0) {
            return false;
        }
        String cookie = buildCookie(resp, data);
        String token = firstNonEmpty(data.getString("x-tt-token"), data.getString("xtt_token"));
        if (cookie.isEmpty() && token == null) {
            return false;
        }
        JSONObject next = JSON.parseObject(state.toJSONString());
        if (!cookie.isEmpty()) next.put("cookie", cookie);
        if (token != null) next.put("x-tt-token", token);
        next.put("expiresAt", System.currentTimeMillis() + DEFAULT_SESSION_TTL_MS);
        next.put("updatedAt", System.currentTimeMillis());
        persist(next);
        return true;
    }

    public synchronized Map<String, Object> login(JSONObject req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String cookie = req.getString("cookie");
        String token = req.getString("x-tt-token");
        if ((cookie == null || cookie.trim().isEmpty()) && (token == null || token.trim().isEmpty())) {
            throw new IllegalArgumentException("必须提供 cookie 或 x-tt-token");
        }
        JSONObject next = new JSONObject(true);
        if (cookie != null && !cookie.trim().isEmpty()) next.put("cookie", cookie.trim());
        if (token != null && !token.trim().isEmpty()) next.put("x-tt-token", token.trim());
        if (req.getString("uid") != null) next.put("uid", req.getString("uid"));
        if (req.getString("refreshToken") != null) next.put("refreshToken", req.getString("refreshToken"));
        long expiresAt = req.getLongValue("expiresAt");
        if (expiresAt > 0) next.put("expiresAt", expiresAt);
        next.put("updatedAt", System.currentTimeMillis());
        next.put("source", "byo-import");
        persist(next);
        log.info("登录态已导入并持久化（uid={} expiresAt={}）", next.getString("uid"), expiresAt);
        return status();
    }

    public synchronized Map<String, Object> logout() {
        clear();
        try {
            Files.deleteIfExists(FILE);
        } catch (Exception e) {
            log.warn("删除登录态文件失败：{}", e.getMessage());
        }
        return status();
    }

    private void clear() {
        state = new JSONObject(true);
    }

    private void persist(JSONObject next) {
        try {
            File parent = FILE.toAbsolutePath().getParent().toFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            Path tmp = Paths.get(FILE.toString() + ".tmp");
            Files.write(tmp, next.toJSONString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
            state = next;
        } catch (Exception e) {
            throw new IllegalStateException("保存登录态失败：" + e.getMessage(), e);
        }
    }

    public Map<String, Object> status() {
        JSONObject s = state;
        Map<String, Object> out = new LinkedHashMap<>();
        boolean in = isLoggedIn();
        out.put("loggedIn", in);
        out.put("source", in ? s.getString("source") : "guest");
        out.put("uid", in ? s.getString("uid") : null);
        out.put("mobile", in ? s.getString("mobile") : null);
        out.put("expiresAt", in ? s.getLongValue("expiresAt") : 0);
        out.put("updatedAt", in ? s.getLongValue("updatedAt") : 0);
        out.put("refreshSupported", in && s.getString("refreshToken") != null);
        out.put("attachedPaths", LOGIN_PREFIXES);
        out.put("cookiePresent", in && s.getString("cookie") != null && !s.getString("cookie").isEmpty());
        out.put("tokenPresent", in && s.getString("x-tt-token") != null && !s.getString("x-tt-token").isEmpty());
        return out;
    }

    private static String validateMobile(String mobile) {
        if (mobile == null || !MOBILE_PATTERN.matcher(mobile.trim()).matches()) {
            throw new IllegalArgumentException("请输入有效的 11 位中国大陆手机号");
        }
        return mobile.trim();
    }

    private static String maskMobile(String mobile) {
        return mobile == null || mobile.length() < 7 ? "(none)"
                : mobile.substring(0, 3) + "****" + mobile.substring(mobile.length() - 4);
    }

    /** com.bytedance.common.utility.StringUtils.encryptWithXor：UTF-8 字节逐字节 XOR 5 → 小写 hex。 */
    public static String xorHex(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(String.format("%02x", (x ^ 5) & 0xff));
        }
        return sb.toString();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }

    private String loginCookieHeader() {
        JSONObject s = state;
        String cookie = s.getString("cookie");
        return cookie == null || cookie.isEmpty() ? null : cookie;
    }

    private String baseQuery() {
        if (profile != null && profile.getBaseQueryRaw() != null) {
            return profile.getBaseQueryRaw();
        }
        return "aid=8662&app_name=novelread&version_code=74932&device_platform=android";
    }

    private String userAgent() {
        if (profile != null) {
            Map<String, String> h = profile.getSessionHeaders();
            if (h.get("user-agent") != null) {
                return h.get("user-agent");
            }
        }
        return "com.phoenix.read/74932 (Linux; U; Android 12; zh_CN; 22041211A; Build/V417IR;tt-ok/3.12.13.20)";
    }

    private PassportResponse postPassport(String path, Map<String, String> form, String cookie) {
        StringBuilder body = new StringBuilder();
        try {
            // 真机 account SDK（com.bytedance.sdk.account.impl.x.c POST 分支）：
            //   URL   = 基础 URL + "?passport-sdk-version=5051455"
            //   body  = 业务 form（mobile/type/...）+ account_sdk_source=app + passport_support_flow
            //           + NetworkParams.putCommonParams(...) 的设备公共参数（aid/device_id/iid/...）
            Map<String, String> bodyMap = new LinkedHashMap<>(form);
            bodyMap.put("account_sdk_source", "app");
            bodyMap.put("passport_support_flow", "");
            if (profile != null) {
                for (Map.Entry<String, String> e : profile.getBaseQuery().entrySet()) {
                    if ("_rticket".equals(e.getKey())) {
                        continue;
                    }
                    if (e.getValue() != null && !e.getValue().isEmpty()) {
                        bodyMap.putIfAbsent(e.getKey(), e.getValue());
                    }
                }
            }
            for (Map.Entry<String, String> e : bodyMap.entrySet()) {
                if (body.length() > 0) body.append('&');
                body.append(java.net.URLEncoder.encode(e.getKey(), "UTF-8"))
                        .append('=')
                        .append(java.net.URLEncoder.encode(e.getValue(), "UTF-8"));
            }
            // passport 请求走独立域名 security.snssdk.com（与业务 apiHost 不同），且与业务请求一样需要 V5 签名头
            String url = "https://" + PASSPORT_HOST + path + "?passport-sdk-version=5051455&_rticket="
                    + System.currentTimeMillis();
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            Map<String, String> reqHeaders = new LinkedHashMap<>();
            if (profile != null) {
                for (Map.Entry<String, String> e : profile.getSessionHeaders().entrySet()) {
                    if (e.getValue() != null && !e.getValue().isEmpty()) {
                        reqHeaders.put(e.getKey(), e.getValue());
                    }
                }
            }
            reqHeaders.put("User-Agent", userAgent());
            reqHeaders.put("Content-Type", "application/x-www-form-urlencoded");
            reqHeaders.put("sdk-version", "2");
            reqHeaders.put("passport-sdk-version", "5051455");
            reqHeaders.put("x-tt-request-tag", "t=0;n=0");
            if (cookie != null) {
                reqHeaders.put("cookie", cookie);
            }
            if (signer != null) {
                com.hongguo.drama.sign.PureMetasecV5Signer.Signed sig = signer.sign(url, bytes);
                url = sig.url;
                reqHeaders.putAll(sig.headers);
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestMethod("POST");
            for (Map.Entry<String, String> e : reqHeaders.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
            int status = conn.getResponseCode();
            InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String raw = "";
            if (is != null) {
                String enc = conn.getContentEncoding();
                try (InputStream in = "gzip".equalsIgnoreCase(enc) ? new java.util.zip.GZIPInputStream(is) : is) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    raw = new String(bo.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            List<String> setCookies = conn.getHeaderFields().get("Set-Cookie");
            if (setCookies == null) setCookies = conn.getHeaderFields().get("set-cookie");
            Map<String, List<String>> headers = new LinkedHashMap<>();
            for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
                if (e.getKey() != null) {
                    headers.put(e.getKey().toLowerCase(), e.getValue());
                }
            }
            conn.disconnect();
            if (status >= 400) {
                log.warn("passport http={} path={} respHeaders={}", status, path, headers);
            }
            JSONObject json = null;
            try {
                json = JSON.parseObject(raw);
            } catch (Exception ignored) {
            }
            return new PassportResponse(status, raw, json,
                    json == null ? null : json.getJSONObject("data"),
                    setCookies == null ? new ArrayList<>() : setCookies, headers);
        } catch (Exception e) {
            throw new IllegalStateException("红果 passport 请求失败 [" + path + "]: " + e.getMessage(), e);
        }
    }

    private static String buildCookie(PassportResponse resp, JSONObject data) {
        Map<String, String> cookies = new LinkedHashMap<>();
        for (String sc : resp.setCookies) {
            String pair = sc.split(";", 2)[0].trim();
            int eq = pair.indexOf('=');
            if (eq > 0) {
                cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        if (data != null) {
            putIfPresent(cookies, "sessionid", data.getString("sessionid"));
            putIfPresent(cookies, "sid_tt", data.getString("sid_tt"));
            putIfPresent(cookies, "uid_tt", data.getString("uid_tt"));
            putIfPresent(cookies, "passport_auth_status", data.getString("passport_auth_status"));
        }
        StringBuilder sb = new StringBuilder();
        for (String key : new String[]{"sessionid", "sid_tt", "uid_tt", "sid_guard",
                "passport_auth_status", "passport_csrf_token", "odin_tt", "store-region"}) {
            String v = cookies.get(key);
            if (v != null && !v.isEmpty() && !"deleted".equals(v)) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(key).append('=').append(v);
            }
        }
        return sb.toString();
    }

    private static void putIfPresent(Map<String, String> m, String key, String v) {
        if (v != null && !v.isEmpty()) {
            m.put(key, v);
        }
    }

    private static String extractCookie(PassportResponse resp, String name) {
        for (String sc : resp.setCookies) {
            String pair = sc.split(";", 2)[0].trim();
            if (pair.startsWith(name + "=")) {
                return pair.substring(name.length() + 1);
            }
        }
        return null;
    }

    private static final class PassportResponse {
        final int status;
        final String raw;
        final JSONObject json;
        final JSONObject data;
        final List<String> setCookies;
        final Map<String, List<String>> headers;

        PassportResponse(int status, String raw, JSONObject json, JSONObject data,
                         List<String> setCookies, Map<String, List<String>> headers) {
            this.status = status;
            this.raw = raw;
            this.json = json;
            this.data = data;
            this.setCookies = setCookies;
            this.headers = headers;
        }

        String header(String name) {
            List<String> v = headers.get(name);
            return v == null || v.isEmpty() ? null : v.get(0);
        }
    }
}
