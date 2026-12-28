package com.hongguo.drama.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Map;

/** 真机 video_model 响应结构回归：video_model 为 JSON 字符串、直链在 video_list[] 内。 */
public class PlaylistTrackParserTest {

    @Test
    public void parseNestedVideoModelString() {
        String vm = "{\"status\":10,\"video_list\":[{\"main_url\":\"https://v26-reading-video.qznovelvod.com/main.mp4\","
                + "\"backup_url\":\"https://v95-reading-video.qznovelvod.com/backup.mp4\","
                + "\"encrypt_info\":{\"spade_a\":\"SPAEDA-TEST\"}}]}";
        JSONObject node = JSON.parseObject("{\"video_model\":" + JSON.toJSONString(vm) + ",\"video_width\":720}");
        Map<String, Object> t = PlaylistService.parseTrack(node);
        Assertions.assertEquals("https://v26-reading-video.qznovelvod.com/main.mp4", t.get("mainUrl"));
        Assertions.assertEquals("https://v95-reading-video.qznovelvod.com/backup.mp4", t.get("backupUrl"));
        Assertions.assertEquals("SPAEDA-TEST", t.get("spadeA"));
    }

    @Test
    public void parseFlatVideoModelObject() {
        JSONObject node = JSON.parseObject("{\"video_model\":{\"main_url\":\"https://cdn/m.mp4\"}}");
        Map<String, Object> t = PlaylistService.parseTrack(node);
        Assertions.assertEquals("https://cdn/m.mp4", t.get("mainUrl"));
        Assertions.assertNull(t.get("spadeA"));
    }
}
