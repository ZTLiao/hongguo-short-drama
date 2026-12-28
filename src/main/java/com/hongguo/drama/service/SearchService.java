package com.hongguo.drama.service;

import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.model.DramaItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 搜索服务：主链路为纯算法 V5 签名的 search/suggest/v（7.4.9.32 未触发官方滑块验证码），
 * 次级链路为 search/tab/v；最终兜底为本地榜单/推荐索引关键词过滤（显式标注来源）。
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    private final HongguoApiClient api;
    private final CacheService cache;
    private final RankService rankService;
    private final RecommendService recommendService;

    public SearchService(HongguoApiClient api, CacheService cache,
                         RankService rankService, RecommendService recommendService) {
        this.api = api;
        this.cache = cache;
        this.rankService = rankService;
        this.recommendService = recommendService;
    }

    public Map<String, Object> search(String query, int limit) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            returnempty("query 不能为空");
        }
        int cap = Math.max(1, Math.min(50, limit));
        String key = "search:" + q + ":" + cap;
        Object cached = cache.get(key);
        if (cached != null) {
            return (Map<String, Object>) cached;
        }

        try {
            JSONObject resp = api.api("GET", "/reading/bookapi/search/suggest/v",
                    null, params("query", q), true);
            JSONObject data = resp.getJSONObject("data");
            log.debug("suggest 响应 code={} len={} dataKeys={} v2={}", resp.getIntValue("code"),
                    resp.toJSONString().length(), data == null ? null : data.keySet(),
                    data == null ? null : data.getJSONArray("query_result_v2") == null
                            ? -1 : data.getJSONArray("query_result_v2").size());
            List<DramaItem> items = DramaParser.fromSuggest(data, "pure-v5:/reading/bookapi/search/suggest/v");
            if (!items.isEmpty()) {
                List<DramaItem> trimmed = new ArrayList<>(items.subList(0, Math.min(cap, items.size())));
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("ok", true);
                result.put("code", 0);
                result.put("query", q);
                result.put("keywords", DramaParser.suggestKeywords(data));
                result.put("items", DramaItem.maps(trimmed));
                result.put("source", "pure-v5:/reading/bookapi/search/suggest/v");
                result.put("signed", true);
                result.put("count", trimmed.size());
                cache.put(key, result, 120);
                return result;
            }
        } catch (Exception e) {
            log.warn("search/suggest/v 失败，尝试 search/tab/v: {}", e.getMessage());
        }

        try {
            JSONObject resp = api.api("GET", "/reading/bookapi/search/tab/v",
                    null, params("tab_name", "feed", "query", q, "offset", "0", "limit", String.valueOf(cap)), true);
            List<DramaItem> items = DramaParser.extract(resp.getJSONObject("data"),
                    "pure-v5:/reading/bookapi/search/tab/v");
            if (!items.isEmpty()) {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("ok", true);
                result.put("code", 0);
                result.put("query", q);
                result.put("items", DramaItem.maps(items.subList(0, Math.min(cap, items.size()))));
                result.put("source", "pure-v5:/reading/bookapi/search/tab/v");
                result.put("signed", true);
                result.put("count", Math.min(cap, items.size()));
                cache.put(key, result, 120);
                return result;
            }
        } catch (Exception e) {
            log.warn("search/tab/v 触发风控或失败，回退本地索引: {}", e.getMessage());
        }

        List<DramaItem> pool = new ArrayList<>();
        try {
            pool.addAll(rankService.rank("recommend", 0, 50).getItems());
        } catch (Exception ignored) {
        }
        try {
            pool.addAll(recommendService.recommend(null, 0, 50).getItems());
        } catch (Exception ignored) {
        }
        List<DramaItem> matched = new ArrayList<>();
        Map<String, DramaItem> seen = new LinkedHashMap<>();
        String lower = q.toLowerCase();
        for (DramaItem it : pool) {
            String hay = String.valueOf(it.getTitle()) + " " + String.valueOf(it.getSubTitle())
                    + " " + String.valueOf(it.getDesc());
            if (hay.toLowerCase().contains(lower)) {
                String k = it.getSeriesId() != null ? it.getSeriesId() : it.getVid();
                if (k != null && !seen.containsKey(k)) {
                    it.setSource("local-index-fallback");
                    seen.put(k, it);
                    matched.add(it);
                }
            }
            if (matched.size() >= cap) {
                break;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("code", 0);
        result.put("query", q);
        result.put("items", DramaItem.maps(matched));
        result.put("source", "local-index-fallback");
        result.put("signed", false);
        result.put("count", matched.size());
        result.put("note", "官方搜索接口触发风控，当前结果为榜单/推荐本地索引过滤");
        cache.put(key, result, 60);
        return result;
    }

    private Map<String, Object> returnempty(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("code", -1);
        m.put("message", msg);
        m.put("count", 0);
        m.put("items", new ArrayList<>());
        return m;
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

}
