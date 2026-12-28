package com.hongguo.drama.service;

import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.model.DramaItem;
import com.hongguo.drama.model.FeedResult;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 推荐服务：/reading/bookapi/bookmall/tab/v（真机验证免签，code=0，首页 tab_item 含真实 video_data）。 */
@Service
public class RecommendService {

    private static final String SOURCE = "unsigned:/reading/bookapi/bookmall/tab/v";

    private final HongguoApiClient api;
    private final CacheService cache;

    public RecommendService(HongguoApiClient api, CacheService cache) {
        this.api = api;
        this.cache = cache;
    }

    public Map<String, Object> filters() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sort", new String[]{"default", "hot", "score", "episodes", "newest"});
        out.put("theme", new String[]{"all", "逆袭", "甜宠", "悬疑", "玄幻", "成长", "虐恋", "都市"});
        out.put("gender", new String[]{"all", "male", "female"});
        out.put("days", new String[]{"all", "7", "30"});
        out.put("setting", new String[]{"all", "modern", "ancient"});
        out.put("background", new String[]{"all", "urban", "fantasy", "history"});
        out.put("note", "sort/theme 由服务端在本地真值索引上执行；gender/days/setting/background 为透传预留维度");
        return out;
    }

    public FeedResult recommend(Map<String, String> filters, int offset, int limit) {
        int off = Math.max(0, offset);
        int cap = Math.max(1, Math.min(50, limit));
        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("offset", String.valueOf(off));
        extra.put("tab_type", "-1");
        extra.put("client_fetch_unlimited_mode", "1");
        extra.put("bottom_tab_type", "0");
        JSONObject resp = api.api("GET", "/reading/bookapi/bookmall/tab/v", null, extra, false);
        JSONObject data = resp.getJSONObject("data");
        List<DramaItem> items = DramaParser.extract(data, SOURCE);

        Map<String, String> f = filters == null ? new LinkedHashMap<>() : filters;
        String theme = f.get("theme");
        if (theme != null && !theme.isEmpty() && !"all".equalsIgnoreCase(theme)) {
            List<DramaItem> filtered = new ArrayList<>();
            for (DramaItem it : items) {
                String hay = String.valueOf(it.getTitle()) + " " + String.valueOf(it.getSubTitle())
                        + " " + String.valueOf(it.getDesc());
                if (hay.contains(theme)) {
                    filtered.add(it);
                }
            }
            items = filtered;
        }
        String sort = f.get("sort");
        if ("hot".equalsIgnoreCase(sort)) {
            items.sort(Comparator.comparing(d -> d.getPlayCnt() == null ? 0L : d.getPlayCnt(), Comparator.reverseOrder()));
        } else if ("score".equalsIgnoreCase(sort)) {
            items.sort(Comparator.comparing(d -> safeDouble(d.getScore()), Comparator.reverseOrder()));
        } else if ("episodes".equalsIgnoreCase(sort)) {
            items.sort(Comparator.comparing(d -> d.getEpisodeCnt() == null ? 0 : d.getEpisodeCnt(), Comparator.reverseOrder()));
        } else if ("newest".equalsIgnoreCase(sort)) {
            items.sort(Comparator.comparing(d -> d.getVid() == null ? "" : d.getVid(), Comparator.reverseOrder()));
        }
        if (items.size() > cap) {
            items = new ArrayList<>(items.subList(0, cap));
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("appliedFilters", f);
        return new FeedResult(items, SOURCE, false, items.size() >= cap, off + cap, meta);
    }

    private static double safeDouble(String s) {
        if (s == null) {
            return 0;
        }
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return 0;
        }
    }
}
