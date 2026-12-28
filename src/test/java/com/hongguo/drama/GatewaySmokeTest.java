package com.hongguo.drama;

import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.service.HongguoApiClient;
import com.hongguo.drama.service.PlaylistService;
import com.hongguo.drama.service.RankService;
import com.hongguo.drama.service.RecommendService;
import com.hongguo.drama.service.SearchService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 端到端 PASS 验收：纯算法 V5 签名 + 真机同源画像 → 搜索/榜单/推荐/播放列表真实条目 > 0。 */
@SpringBootTest
public class GatewaySmokeTest {

    @Autowired
    private HongguoApiClient client;
    @Autowired
    private SearchService searchService;
    @Autowired
    private RankService rankService;
    @Autowired
    private RecommendService recommendService;
    @Autowired
    private PlaylistService playlistService;

    @Test
    public void pureAlgorithmSignedSearchSuggestReturnsRealItems() {
        Map<String, String> q = new LinkedHashMap<>();
        q.put("query", "影剧");
        JSONObject resp = client.api("GET", "/reading/bookapi/search/suggest/v", null, q, true);
        Assertions.assertEquals(0, resp.getIntValue("code"));
        JSONObject data = resp.getJSONObject("data");
        Assertions.assertNotNull(data);
        Assertions.assertNotNull(data.getJSONArray("query_result_v2"));
        Assertions.assertTrue(data.getJSONArray("query_result_v2").size() > 0, "未达到 PASS 判据");
        System.out.println(" PASS_SEARCH_SUGGEST=" + data.getJSONArray("query_result_v2").size());
    }

    @Test
    public void searchServiceReturnsRealItems() {
        Map<String, Object> r = searchService.search("影剧", 10);
        Assertions.assertEquals("pure-v5:/reading/bookapi/search/suggest/v", r.get("source"));
        Assertions.assertTrue((Integer) r.get("count") > 0);
        System.out.println(" PASS_SEARCH_SERVICE=" + r.get("count"));
    }

    @Test
    public void rankReturnsRealItems() {
        Assertions.assertTrue(rankService.rank("recommend", 0, 10).getItems().size() > 0);
        System.out.println(" PASS_RANK=" + rankService.rank("recommend", 0, 10).getItems().size());
    }

    @Test
    public void recommendReturnsRealItems() {
        Assertions.assertTrue(recommendService.recommend(null, 0, 10).getItems().size() > 0);
        System.out.println(" PASS_RECOMMEND=" + recommendService.recommend(null, 0, 10).getItems().size());
    }

    @Test
    public void playlistReturnsRealEpisodes() {
        Map<String, Object> pl = playlistService.playlist("7705347789412125721", 50);
        Assertions.assertTrue((Boolean) pl.get("ok"));
        Assertions.assertEquals("pure-v5:/novel/player/multi_video_detail/v1/", pl.get("source"));
        List<?> eps = (List<?>) pl.get("episodes");
        Assertions.assertNotNull(eps);
        Assertions.assertTrue(eps.size() > 0, "未达到 PASS 判据");
        System.out.println(" PASS_PLAYLIST=" + eps.size() + " title=" + pl.get("title"));
    }
}
