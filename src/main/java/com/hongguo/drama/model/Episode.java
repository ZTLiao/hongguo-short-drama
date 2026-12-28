package com.hongguo.drama.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** 单集信息；mainUrl/spadeA 由 video_model 补充，不可用时显式为 null。 */
public class Episode {
    private String vid;
    private Integer index;
    private String title;
    private String cover;
    private Integer duration;
    private String mainUrl;
    private String spadeA;

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("vid", vid);
        m.put("index", index);
        m.put("title", title);
        m.put("cover", cover);
        m.put("duration", duration);
        m.put("mainUrl", mainUrl);
        m.put("spadeA", spadeA);
        return m;
    }

    public String getVid() { return vid; }
    public void setVid(String vid) { this.vid = vid; }
    public Integer getIndex() { return index; }
    public void setIndex(Integer index) { this.index = index; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCover() { return cover; }
    public void setCover(String cover) { this.cover = cover; }
    public Integer getDuration() { return duration; }
    public void setDuration(Integer duration) { this.duration = duration; }
    public String getMainUrl() { return mainUrl; }
    public void setMainUrl(String mainUrl) { this.mainUrl = mainUrl; }
    public String getSpadeA() { return spadeA; }
    public void setSpadeA(String spadeA) { this.spadeA = spadeA; }
}
