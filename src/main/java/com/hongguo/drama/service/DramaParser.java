package com.hongguo.drama.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.model.DramaItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 从红果多层级 cell/video_data 响应中递归抽取统一短剧条目。 */
public final class DramaParser {

    private DramaParser() {
    }

    public static List<DramaItem> extract(JSONObject root, String source) {
        List<DramaItem> out = new ArrayList<>();
        Map<String, DramaItem> seen = new LinkedHashMap<>();
        if (root == null) {
            return out;
        }
        walk(root, seen, source, 0);
        out.addAll(seen.values());
        return out;
    }

    private static void walk(Object node, Map<String, DramaItem> seen, String source, int depth) {
        if (node == null || depth > 12) {
            return;
        }
        if (node instanceof JSONArray) {
            for (Object o : (JSONArray) node) {
                walk(o, seen, source, depth + 1);
            }
            return;
        }
        if (!(node instanceof JSONObject)) {
            return;
        }
        JSONObject obj = (JSONObject) node;
        if (isVideoLike(obj)) {
            DramaItem item = fromVideo(obj, source);
            if (item != null) {
                String key = item.getSeriesId() != null ? "s:" + item.getSeriesId() : "v:" + item.getVid();
                if (key != null && !seen.containsKey(key)) {
                    seen.put(key, item);
                }
            }
        }
        for (String k : obj.keySet()) {
            Object v = obj.get(k);
            if (v instanceof JSONObject || v instanceof JSONArray) {
                walk(v, seen, source, depth + 1);
            }
        }
    }

    private static boolean isVideoLike(JSONObject o) {
        boolean hasId = o.containsKey("vid") || o.containsKey("series_id") || o.containsKey("seriesId");
        boolean hasTitle = o.containsKey("title") || o.containsKey("series_title");
        return hasId && hasTitle;
    }

    public static DramaItem fromVideo(JSONObject o, String source) {
        DramaItem d = new DramaItem();
        d.setVid(str(o, "vid"));
        d.setSeriesId(str(o, "series_id") != null ? str(o, "series_id") : str(o, "seriesId"));
        d.setTitle(str(o, "title") != null ? str(o, "title") : str(o, "series_title"));
        d.setSubTitle(str(o, "sub_title"));
        // 上游封面为签名 HEIC，统一改写为浏览器可显示的 JPEG 缩略图
        d.setCover(CoverUrls.cover(str(o, "cover") != null ? str(o, "cover") : str(o, "series_cover")));
        String desc = str(o, "video_desc");
        if (desc == null) {
            desc = str(o, "series_intro");
        }
        if (desc == null) {
            desc = str(o, "abstract");
        }
        d.setDesc(desc);
        d.setEpisodeCnt(intVal(o, "episode_cnt"));
        d.setPlayCnt(longVal(o, "play_cnt") != null ? longVal(o, "play_cnt") : longVal(o, "series_play_cnt"));
        d.setScore(str(o, "score"));
        d.setDuration(intVal(o, "duration"));
        d.setRank(intVal(o, "rank"));
        d.setSource(source);
        if (d.getTitle() == null && d.getSeriesId() == null && d.getVid() == null) {
            return null;
        }
        return d;
    }

    private static String str(JSONObject o, String key) {
        Object v = o.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v);
        return s.isEmpty() ? null : s;
    }

    private static Integer intVal(JSONObject o, String key) {
        Object v = o.get(key);
        if (v == null) {
            return null;
        }
        try {
            return (int) Long.parseLong(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }

    private static Long longVal(JSONObject o, String key) {
        Object v = o.get(key);
        if (v == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }

    /** 从 search/suggest/v 的 query_result_v2 中提取条目。 */
    public static List<DramaItem> fromSuggest(JSONObject data, String source) {
        List<DramaItem> out = new ArrayList<>();
        if (data == null) {
            return out;
        }
        JSONArray arr = data.getJSONArray("query_result_v2");
        if (arr == null) {
            return out;
        }
        Map<String, DramaItem> seen = new LinkedHashMap<>();
        for (int i = 0; i < arr.size(); i++) {
            JSONObject e = arr.getJSONObject(i);
            if (e == null) {
                continue;
            }
            JSONObject vd = e.getJSONObject("video_data");
            if (vd == null) {
                continue;
            }
            DramaItem item = fromVideo(vd, source);
            if (item == null) {
                continue;
            }
            if (item.getTitle() == null) {
                item.setTitle(e.getString("name"));
            }
            String key = item.getSeriesId() != null ? "s:" + item.getSeriesId() : "v:" + item.getVid();
            if (!seen.containsKey(key)) {
                item.setRank(out.size() + 1);
                seen.put(key, item);
                out.add(item);
            }
        }
        return out;
    }

    public static List<String> suggestKeywords(JSONObject data) {
        List<String> out = new ArrayList<>();
        if (data == null) {
            return out;
        }
        JSONArray arr = data.getJSONArray("query_result");
        if (arr == null) {
            return out;
        }
        for (int i = 0; i < arr.size(); i++) {
            String s = arr.getString(i);
            if (s != null && !s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }
}
