package com.hongguo.drama.config;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 设备画像与会话凭证：保证「设备 query、UA、签名输入、HTTP 头」同源。
 * 配置文件不入库，支持 BYO 注入与真机抓包生成。
 */
@Service
public class DeviceProfileService {

    private static final Logger log = LoggerFactory.getLogger(DeviceProfileService.class);

    @Value("${hongguo.session-file:config/session.json}")
    private String sessionFile;
    @Value("${hongguo.api-host:api5-normal-sinfonlinea.fqnovel.com}")
    private String defaultApiHost;

    private volatile JSONObject config = new JSONObject();
    private volatile File file;
    private volatile String identityKey = "";

    @PostConstruct
    public void init() {
        file = new File(sessionFile);
        reload();
    }

    public synchronized void reload() {
        if (file != null && file.exists()) {
            try {
                config = JSON.parseObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                identityKey = computeIdentityKey(config);
                log.info("已加载设备画像 apiHost={} deviceId={} iid={} loggedIn={}",
                        getApiHost(), mask(getBaseQuery().get("device_id")), mask(getBaseQuery().get("iid")),
                        isLoggedIn());
            } catch (Exception e) {
                log.error("加载设备画像失败: {}", e.getMessage());
            }
        } else {
            config = defaultConfig();
            identityKey = computeIdentityKey(config);
            log.warn("未找到 {}，使用默认游客画像（请通过 /api/session/update 或 tools/capture_session.js 注入）", sessionFile);
        }
    }

    private JSONObject defaultConfig() {
        JSONObject c = new JSONObject(true);
        c.put("apiHost", defaultApiHost);
        JSONObject q = new JSONObject(true);
        q.put("aid", "8662");
        q.put("app_name", "novelread");
        q.put("version_code", "74932");
        q.put("version_name", "7.4.9.32");
        q.put("device_platform", "android");
        q.put("os_version", "12");
        q.put("channel", "update");
        c.put("baseQuery", q);
        c.put("sessionHeaders", new JSONObject(true));
        return c;
    }

    public String getApiHost() {
        return config.getString("apiHost") != null ? config.getString("apiHost") : defaultApiHost;
    }

    public String getBaseQueryRaw() {
        String raw = config.getString("baseQueryRaw");
        return raw == null || raw.isEmpty() ? null : raw;
    }

    public Map<String, String> getBaseQuery() {
        JSONObject q = config.getJSONObject("baseQuery");
        Map<String, String> out = new LinkedHashMap<>();
        if (q != null) {
            for (String k : q.keySet()) {
                if (q.get(k) != null) {
                    out.put(k, String.valueOf(q.get(k)));
                }
            }
        }
        return Collections.unmodifiableMap(out);
    }

    public Map<String, String> getSessionHeaders() {
        JSONObject h = config.getJSONObject("sessionHeaders");
        Map<String, String> out = new LinkedHashMap<>();
        if (h != null) {
            for (String k : h.keySet()) {
                if (h.get(k) != null) {
                    out.put(k, String.valueOf(h.get(k)));
                }
            }
        }
        return Collections.unmodifiableMap(out);
    }

    public boolean isLoggedIn() {
        Map<String, String> h = getSessionHeaders();
        String token = h.get("x-tt-token");
        return token != null && !token.trim().isEmpty();
    }

    /** BYO 注入设备参数与会话头，原子落盘。传入 null 的字段保持不变。 */
    public synchronized void update(Map<String, String> deviceQuery, Map<String, String> sessionHeaders,
                                    String apiHost, String baseQueryRaw) {
        JSONObject next = JSON.parseObject(config.toJSONString());
        if (deviceQuery != null) {
            JSONObject q = next.getJSONObject("baseQuery");
            if (q == null) {
                q = new JSONObject(true);
                next.put("baseQuery", q);
            }
            for (Map.Entry<String, String> e : deviceQuery.entrySet()) {
                if (e.getValue() != null) {
                    q.put(e.getKey(), e.getValue());
                }
            }
        }
        if (sessionHeaders != null) {
            JSONObject h = next.getJSONObject("sessionHeaders");
            if (h == null) {
                h = new JSONObject(true);
                next.put("sessionHeaders", h);
            }
            for (Map.Entry<String, String> e : sessionHeaders.entrySet()) {
                if (e.getValue() != null) {
                    h.put(e.getKey(), e.getValue());
                }
            }
        }
        if (apiHost != null && !apiHost.isEmpty()) {
            next.put("apiHost", apiHost);
        }
        if (baseQueryRaw != null && !baseQueryRaw.isEmpty()) {
            next.put("baseQueryRaw", baseQueryRaw);
        }
        save(next);
    }

    private void save(JSONObject next) {
        try {
            File target = (file != null) ? file : new File(sessionFile);
            File parent = target.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            File tmp = new File(target.getAbsolutePath() + ".tmp");
            Files.write(tmp.toPath(), next.toJSONString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            config = next;
            identityKey = computeIdentityKey(next);
            file = target;
            log.info("设备画像已更新 apiHost={} deviceId={} loggedIn={}",
                    getApiHost(), mask(getBaseQuery().get("device_id")), isLoggedIn());
        } catch (Exception e) {
            throw new IllegalStateException("保存设备画像失败: " + e.getMessage(), e);
        }
    }

    public JSONObject raw() {
        return config;
    }

    /** 设备身份指纹：轮换后变化，供签名器重建 Medusa 信封。 */
    public String getIdentityKey() {
        return identityKey;
    }

    private static String computeIdentityKey(JSONObject c) {
        JSONObject q = c == null ? null : c.getJSONObject("baseQuery");
        String raw = c == null ? null : c.getString("baseQueryRaw");
        String deviceId = q == null ? "" : String.valueOf(q.get("device_id"));
        String iid = q == null ? "" : String.valueOf(q.get("iid"));
        String cdid = q == null ? "" : String.valueOf(q.get("cdid"));
        return deviceId + "|" + iid + "|" + cdid + "|" + (raw == null ? "" : raw.length());
    }

    public Map<String, Object> sanitizedSummary() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("apiHost", getApiHost());
        out.put("aid", getBaseQuery().get("aid"));
        out.put("versionCode", getBaseQuery().get("version_code"));
        out.put("versionName", getBaseQuery().get("version_name"));
        out.put("deviceId", mask(getBaseQuery().get("device_id")));
        out.put("iid", mask(getBaseQuery().get("iid")));
        out.put("cdid", mask(getBaseQuery().get("cdid")));
        out.put("sessionFile", sessionFile);
        out.put("loggedIn", isLoggedIn());
        out.put("cookieKeys", getSessionHeaders().containsKey("cookie") ? "cookie" : "(none)");
        return out;
    }

    private static String mask(String v) {
        if (v == null || v.isEmpty()) {
            return "(none)";
        }
        if (v.length() <= 6) {
            return v.substring(0, 2) + "***";
        }
        return v.substring(0, 4) + "***" + v.substring(v.length() - 4);
    }
}
