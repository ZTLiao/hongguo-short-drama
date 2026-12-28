package com.hongguo.drama.service;

import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.model.DramaItem;
import com.hongguo.drama.model.FeedResult;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 榜单服务：/reading/bookapi/bookmall/cell/change/v（真机验证免签，code=0）。 */
@Service
public class RankService {

    private static final String DEFAULT_CELL_ID = "7470092475068071998";
    private static final String SOURCE = "unsigned:/reading/bookapi/bookmall/cell/change/v";

    private final HongguoApiClient api;
    private final CacheService cache;

    public RankService(HongguoApiClient api, CacheService cache) {
        this.api = api;
        this.cache = cache;
    }

    public Map<String, String> boards() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("recommend", DEFAULT_CELL_ID);
        m.put("hot", DEFAULT_CELL_ID);
        m.put("default", DEFAULT_CELL_ID);
        return m;
    }

    public FeedResult rank(String board, int offset, int limit) {
        String cellId = boards().getOrDefault(board == null ? "recommend" : board.toLowerCase(), DEFAULT_CELL_ID);
        int off = Math.max(0, offset);
        int cap = Math.max(1, Math.min(50, limit));
        String key = "rank:" + cellId + ":" + off + ":" + cap;
        Object cached = cache.get(key);
        if (cached instanceof FeedResult) {
            return (FeedResult) cached;
        }
        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("cell_id", cellId);
        extra.put("tab_type", "26");
        extra.put("offset", String.valueOf(off));
        JSONObject resp = api.api("GET", "/reading/bookapi/bookmall/cell/change/v", null, extra, false);
        JSONObject data = resp.getJSONObject("data");
        JSONObject view = data == null ? null : data.getJSONObject("cell_view");
        List<DramaItem> items = DramaParser.extract(view, SOURCE);
        if (items.size() > cap) {
            items = new ArrayList<>(items.subList(0, cap));
        }
        for (int i = 0; i < items.size(); i++) {
            items.get(i).setRank(off + i + 1);
        }
        boolean hasMore = view != null && view.getBooleanValue("has_more");
        Integer nextOffset = view != null ? view.getInteger("next_offset") : null;
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("cellId", cellId);
        meta.put("cellName", view == null ? null : view.getString("cell_name"));
        meta.put("recommendText", view == null ? null : view.getString("recommend_text"));
        meta.put("sessionId", view == null ? null : view.getString("session_id"));
        FeedResult out = new FeedResult(items, SOURCE, false, hasMore, nextOffset, meta);
        cache.put(key, out, 180);
        return out;
    }
}
