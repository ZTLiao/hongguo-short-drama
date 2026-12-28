package com.hongguo.drama.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 登录后专属接口：个人中心（/reading/user/info/v）、我的追更（/reading/user/subscribe/list/v0/）、
 * 浏览历史（/reading/bookapi/read_history/list/v）、钱包（/reading/user/wallet/account/info/v）。
 *
 * <p>仅在登录态（cookie + x-tt-token 已由 {@link LoginService} 附加）下调用；游客态直接拒绝，
 * 避免把游客 id（req_id 为设备虚拟 id）当作真实用户数据返回。
 */
@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final HongguoApiClient api;
    private final LoginService login;
    private final CacheService cache;

    public UserService(HongguoApiClient api, LoginService login, CacheService cache) {
        this.api = api;
        this.login = login;
        this.cache = cache;
    }

    private void requireLogin() {
        if (!login.isLoggedIn()) {
            throw new IllegalStateException("需要登录：请先完成短信登录（POST /api/login/sms/send → "
                    + "POST /api/login/sms/verify）或导入凭据（POST /api/login）");
        }
    }

    /** 个人中心：真实用户昵称 / 红果号 / uid（req_id 必须等于登录 uid 才认定登录态生效）。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> me() {
        requireLogin();
        String key = "user:me";
        Object cached = cache.get(key);
        if (cached != null) {
            return (Map<String, Object>) cached;
        }
        JSONObject resp = api.api("GET", "/reading/user/info/v", null, null, true);
        JSONObject data = resp.getJSONObject("data");
        if (data == null) {
            throw new IllegalStateException("上游未返回 data");
        }
        String reqId = data.getString("req_id");
        String loginUid = login.status().get("uid") == null ? null : String.valueOf(login.status().get("uid"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("code", 0);
        out.put("source", "login:/reading/user/info/v");
        out.put("uid", reqId);
        out.put("loginUid", loginUid);
        out.put("uidMatches", loginUid != null && loginUid.equals(reqId));
        out.put("nickname", data.getString("user_name"));
        out.put("hongguoId", data.getString("biz_user_id"));
        out.put("avatarUrl", data.getString("avatar_url"));
        out.put("description", data.getString("description"));
        out.put("gender", data.get("gender"));
        out.put("hasSetAvatar", data.getBooleanValue("has_set_avatar"));
        out.put("hasSetUsername", data.getBooleanValue("has_set_username"));
        out.put("activeDays7d", data.getString("active_days_7d"));
        out.put("vip", data.getJSONObject("vip_info"));
        out.put("signed", true);
        cache.put(key, out, 60);
        log.info("个人中心：uid={} nickname={} uidMatches={}", reqId, data.getString("user_name"), out.get("uidMatches"));
        return out;
    }

    /** 我的追更（订阅列表）。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> subscribe(int offset, int limit) {
        requireLogin();
        int off = Math.max(0, offset);
        int cap = Math.max(1, Math.min(50, limit));
        String key = "user:subscribe:" + off + ":" + cap;
        Object cached = cache.get(key);
        if (cached != null) {
            return (Map<String, Object>) cached;
        }
        Map<String, String> q = new LinkedHashMap<>();
        q.put("offset", String.valueOf(off));
        q.put("count", String.valueOf(cap));
        JSONObject resp = api.api("GET", "/reading/user/subscribe/list/v0/", null, q, true);
        JSONObject data = resp.getJSONObject("data");
        JSONArray items = data == null ? null : data.getJSONArray("subscribe_items");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("code", 0);
        out.put("source", "login:/reading/user/subscribe/list/v0/");
        out.put("signed", true);
        out.put("count", items == null ? 0 : items.size());
        out.put("items", items == null ? new JSONArray() : items);
        out.put("onlineTotal", data == null ? null : data.get("online_total_count"));
        out.put("offlineTotal", data == null ? null : data.get("offline_total_count"));
        out.put("seriesAlbumCount", data == null ? null : data.get("series_album_count"));
        out.put("hasMore", data != null && data.getBooleanValue("has_more"));
        out.put("nextOffset", data == null ? null : data.get("next_offset"));
        cache.put(key, out, 30);
        return out;
    }

    /** 我的收藏 / 书架（短剧）。真机 7.4.9.32：“收藏成功”后调用 /reading/bookapi/bookshelf/video/list/v。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> bookshelf() {
        requireLogin();
        String key = "user:bookshelf";
        Object cached = cache.get(key);
        if (cached != null) {
            return (Map<String, Object>) cached;
        }
        JSONObject resp = api.api("GET", "/reading/bookapi/bookshelf/video/list/v", null, null, true);
        JSONObject data = resp.getJSONObject("data");
        JSONArray items = data == null ? null : data.getJSONArray("video_shelf_info");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("code", 0);
        out.put("source", "login:/reading/bookapi/bookshelf/video/list/v");
        out.put("signed", true);
        out.put("count", items == null ? 0 : items.size());
        out.put("items", items == null ? new JSONArray() : items);
        out.put("maxBookshelfCount", data == null ? null : data.get("max_bookshelf_cnt"));
        cache.put(key, out, 30);
        return out;
    }

    /** 浏览历史列表。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> history(int offset, int limit) {
        requireLogin();
        int off = Math.max(0, offset);
        int cap = Math.max(1, Math.min(50, limit));
        String key = "user:history:" + off + ":" + cap;
        Object cached = cache.get(key);
        if (cached != null) {
            return (Map<String, Object>) cached;
        }
        Map<String, String> q = new LinkedHashMap<>();
        q.put("offset", String.valueOf(off));
        q.put("count", String.valueOf(cap));
        JSONObject resp = api.api("GET", "/reading/bookapi/read_history/list/v", null, q, true);
        JSONObject data = resp.getJSONObject("data");
        JSONArray items = data == null ? null : data.getJSONArray("data_list");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("code", 0);
        out.put("source", "login:/reading/bookapi/read_history/list/v");
        out.put("signed", true);
        out.put("count", items == null ? 0 : items.size());
        out.put("total", data == null ? null : data.get("total"));
        out.put("items", items == null ? new JSONArray() : items);
        out.put("hasMore", data != null && data.getBooleanValue("has_more"));
        out.put("nextOffset", data == null ? null : data.get("next_offset"));
        cache.put(key, out, 30);
        return out;
    }

    /** 钱包 / 账户资产。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> wallet() {
        requireLogin();
        String key = "user:wallet";
        Object cached = cache.get(key);
        if (cached != null) {
            return (Map<String, Object>) cached;
        }
        JSONObject resp = api.api("GET", "/reading/user/wallet/account/info/v", null, null, true);
        JSONObject data = resp.getJSONObject("data");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("code", 0);
        out.put("source", "login:/reading/user/wallet/account/info/v");
        out.put("signed", true);
        out.put("totalCoin", data == null ? null : data.get("total_coin"));
        out.put("coinBalance", data == null ? null : data.get("coin_balance"));
        out.put("totalBookPurchase", data == null ? null : data.get("total_book_purchase"));
        cache.put(key, out, 30);
        return out;
    }
}
