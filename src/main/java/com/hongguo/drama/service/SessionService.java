package com.hongguo.drama.service;

import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.config.DeviceProfileService;
import com.hongguo.drama.sign.PureMetasecV5Signer;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 会话画像查询与 BYO 注入服务。 */
@Service
public class SessionService {

    private final DeviceProfileService profile;
    private final PureMetasecV5Signer signer;
    private final LoginService login;
    private final CacheService cache;

    public SessionService(DeviceProfileService profile, PureMetasecV5Signer signer,
                          LoginService login, CacheService cache) {
        this.profile = profile;
        this.signer = signer;
        this.login = login;
        this.cache = cache;
    }

    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> self = signer.selfTest();
        boolean ready = Boolean.TRUE.equals(self.get("valid"));
        out.put("ok", ready);
        out.put("signBackend", "pure-algorithm-v04.10.03");
        out.put("signReady", ready);
        out.put("signCount", signer.getSignCount());
        out.put("login", login.status());
        out.put("profile", profile.sanitizedSummary());
        return out;
    }

    public Map<String, Object> update(JSONObject req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        Map<String, String> q = toStringMap(req.getJSONObject("deviceQuery"));
        Map<String, String> h = toStringMap(req.getJSONObject("sessionHeaders"));
        String apiHost = req.getString("apiHost");
        String baseQueryRaw = req.getString("baseQueryRaw");
        profile.update(q, h, apiHost, baseQueryRaw);
        cache.clear();
        return status();
    }

    private static Map<String, String> toStringMap(JSONObject o) {
        Map<String, String> out = new LinkedHashMap<>();
        if (o != null) {
            for (String k : o.keySet()) {
                if (o.get(k) != null) {
                    out.put(k, String.valueOf(o.get(k)));
                }
            }
        }
        return out;
    }
}
