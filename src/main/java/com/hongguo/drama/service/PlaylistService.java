package com.hongguo.drama.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.model.Episode;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 在线播放列表服务：
 * 1) 使用纯算法 V5 签名 + gzip body 调 /novel/player/multi_video_detail/v1/ 获取完整剧集列表；
 * 2) 尝试用 /novel/player/multi_video_model/player/v1 补充 main_url / encrypt_info.spade_a。
 */
@Service
public class PlaylistService {

    private static final String DETAIL_PATH = "/novel/player/multi_video_detail/v1/";
    private static final String MODEL_PATH = "/novel/player/multi_video_model/player/v1";
    private static final String SOURCE = "pure-v5:" + DETAIL_PATH;

    private final HongguoApiClient api;
    private final CacheService cache;

    public PlaylistService(HongguoApiClient api, CacheService cache) {
        this.api = api;
        this.cache = cache;
    }

    public Map<String, Object> playlist(String seriesId, int limit) {
        if (seriesId == null || seriesId.trim().isEmpty()) {
            return err("seriesId 不能为空");
        }
        int cap = Math.max(1, Math.min(200, limit));
        String key = "playlist:" + seriesId + ":" + cap;
        Object cached = cache.get(key);
        if (cached != null) {
            return (Map<String, Object>) cached;
        }
        JSONObject body = new JSONObject(true);
        JSONObject biz = new JSONObject(true);
        biz.put("detail_page_version", 0);
        biz.put("disable_digg_stat", false);
        biz.put("disable_video_relate_book", false);
        biz.put("need_all_video_definition", false);
        biz.put("need_mp4_align", false);
        biz.put("screen_width_px", "900");
        biz.put("source", 7);
        biz.put("use_os_player", false);
        biz.put("use_server_dns", false);
        body.put("biz_param", biz);
        body.put("series_id", seriesId);

        JSONObject resp = api.api("POST", DETAIL_PATH, body, null, true);
        JSONObject data = resp.getJSONObject("data");
        JSONObject series = data == null ? null : data.getJSONObject(seriesId);
        JSONObject vd = series == null ? null : series.getJSONObject("video_data");
        if (vd == null) {
            return err("响应缺少 data." + seriesId + ".video_data");
        }
        JSONArray list = vd.getJSONArray("video_list");
        List<Episode> episodes = new ArrayList<>();
        if (list != null) {
            for (int i = 0; i < list.size() && episodes.size() < cap; i++) {
                JSONObject e = list.getJSONObject(i);
                if (e == null) {
                    continue;
                }
                Episode ep = new Episode();
                ep.setVid(e.getString("vid"));
                ep.setIndex(e.getInteger("vid_index") != null ? e.getInteger("vid_index") : episodes.size() + 1);
                ep.setTitle(e.getString("title"));
                ep.setCover(CoverUrls.cover(e.getString("cover") != null ? e.getString("cover") : e.getString("episode_cover")));
                ep.setDuration(e.getInteger("duration"));
                episodes.add(ep);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("code", 0);
        out.put("source", SOURCE);
        out.put("signed", true);
        out.put("seriesId", seriesId);
        out.put("title", vd.getString("series_title"));
        out.put("cover", CoverUrls.cover(vd.getString("series_cover")));
        out.put("intro", vd.getString("series_intro"));
        out.put("episodeCnt", vd.getInteger("episode_cnt"));
        out.put("playCnt", vd.getLong("series_play_cnt"));
        out.put("count", episodes.size());
        List<Map<String, Object>> epMaps = new ArrayList<>();
        for (Episode e : episodes) {
            epMaps.add(e.toMap());
        }
        out.put("episodes", epMaps);
        cache.put(key, out, 300);
        return out;
    }

    /** 尝试补充播放地址；若网关对 video_model 静默拦截，返回显式 available=false 而非伪造数据。 */
    public Map<String, Object> tracks(String seriesId, String vidsCsv, int limit) {
        int cap = Math.max(1, Math.min(5, limit));
        String key = "tracks:" + seriesId + ":" + vidsCsv + ":" + cap;
        Object cached = cache.get(key);
        if (cached != null) {
            return (Map<String, Object>) cached;
        }
        List<String> vids = new ArrayList<>();
        if (vidsCsv != null && !vidsCsv.trim().isEmpty()) {
            for (String v : vidsCsv.split(",")) {
                if (!v.trim().isEmpty()) {
                    vids.add(v.trim());
                }
                if (vids.size() >= cap) {
                    break;
                }
            }
        } else {
            Map<String, Object> pl = playlist(seriesId, cap);
            if (!Boolean.TRUE.equals(pl.get("ok"))) {
                return err(String.valueOf(pl.get("message")));
            }
            List<Map<String, Object>> eps = (List<Map<String, Object>>) pl.get("episodes");
            if (eps != null) {
                for (Map<String, Object> e : eps) {
                    vids.add(String.valueOf(e.get("vid")));
                }
            }
        }
        if (vids.isEmpty()) {
            return err("seriesId 与 vids 均未提供有效剧集 ID");
        }
        JSONObject body = new JSONObject(true);
        JSONObject biz = new JSONObject(true);
        biz.put("detail_page_version", 0);
        biz.put("device_level", 3);
        biz.put("disable_digg_stat", false);
        biz.put("disable_video_relate_book", false);
        biz.put("need_all_video_definition", true);
        biz.put("need_mp4_align", false);
        biz.put("use_os_player", false);
        biz.put("use_server_dns", false);
        biz.put("video_platform", 1024);
        body.put("biz_param", biz);
        body.put("dr_scene", "player");
        JSONObject map = new JSONObject(true);
        map.put("1004", vids);
        body.put("mixed_video_id_map", map);
        List<Map<String, Object>> tracks = new ArrayList<>();
        boolean available = false;
        String note = null;
        try {
            JSONObject resp = api.api("POST", MODEL_PATH, body, null, true);
            JSONObject data = resp.getJSONObject("data");
            if (data != null) {
                for (String vid : vids) {
                    Object node = data.get(vid);
                    if (node instanceof JSONObject) {
                        Map<String, Object> t = parseTrack((JSONObject) node);
                        t.put("vid", vid);
                        t.put("playUrl", CoverUrls.playable((String) t.get("mainUrl")));
                        t.put("playBackupUrl", CoverUrls.playable((String) t.get("backupUrl")));
                        if (t.get("mainUrl") != null || t.get("spadeA") != null) {
                            available = true;
                        }
                        tracks.add(t);
                    }
                }
            }
        } catch (Exception e) {
            note = "video_model 网关未返回可用数据: " + e.getMessage();
        }
        for (String vid : vids) {
            boolean present = false;
            for (Map<String, Object> t : tracks) {
                if (vid.equals(t.get("vid"))) {
                    present = true;
                    break;
                }
            }
            if (!present) {
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("vid", vid);
                t.put("mainUrl", null);
                t.put("backupUrl", null);
                t.put("spadeA", null);
                t.put("playUrl", null);
                t.put("playBackupUrl", null);
                tracks.add(t);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("code", 0);
        out.put("source", "pure-v5:" + MODEL_PATH);
        out.put("available", available);
        out.put("count", tracks.size());
        out.put("tracks", tracks);
        if (note != null) {
            out.put("note", note);
        }
        // 网关对 video_model 的静默拦截在会话内稳定，缓存负结果避免重复消耗原生签名与网关配额；
        // 换会话时 SessionService.update() 会清空缓存。
        cache.put(key, out, available ? 60_000L : 120_000L);
        return out;
    }

    /** 解析真机 video_model 节点；兼容 video_model 为 JSON 字符串或对象、直链位于 video_list[] 的结构。 */
    static Map<String, Object> parseTrack(JSONObject item) {
        JSONObject vm = parseJsonObject(item.get("video_model"));
        if (vm == null) {
            vm = item;
        }
        String mainUrl = firstNonEmpty(vm, "main_url", "mainUrl");
        String backupUrl = firstNonEmpty(vm, "backup_url", "backupUrl");
        String spadeA = extractSpadeA(vm);
        JSONArray vlist = vm.getJSONArray("video_list");
        if (vlist == null && vm.get("video_list") instanceof String) {
            vlist = JSON.parseArray((String) vm.get("video_list"));
        }
        if (vlist != null) {
            for (int i = 0; i < vlist.size(); i++) {
                JSONObject v = vlist.getJSONObject(i);
                if (v == null) {
                    continue;
                }
                String u = firstNonEmpty(v, "main_url", "mainUrl");
                String b = firstNonEmpty(v, "backup_url", "backupUrl");
                String s = extractSpadeA(v);
                if (u != null) {
                    mainUrl = u;
                }
                if (b != null) {
                    backupUrl = b;
                }
                if (s != null) {
                    spadeA = s;
                }
                if (mainUrl != null || spadeA != null) {
                    break;
                }
            }
        }
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("mainUrl", mainUrl);
        t.put("backupUrl", backupUrl);
        t.put("spadeA", spadeA);
        return t;
    }

    private static JSONObject parseJsonObject(Object value) {
        if (value instanceof JSONObject) {
            return (JSONObject) value;
        }
        if (value instanceof String) {
            String s = ((String) value).trim();
            if (s.startsWith("{")) {
                try {
                    return JSON.parseObject(s);
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private static String extractSpadeA(JSONObject o) {
        JSONObject enc = parseJsonObject(o.get("encrypt_info"));
        if (enc == null) {
            enc = parseJsonObject(o.get("encrypt_info_json"));
        }
        return enc == null ? null : enc.getString("spade_a");
    }

    private static String firstNonEmpty(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.getString(k);
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    private static Map<String, Object> err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("code", -1);
        m.put("message", msg);
        m.put("count", 0);
        return m;
    }
}
