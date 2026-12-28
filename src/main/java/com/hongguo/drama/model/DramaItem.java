package com.hongguo.drama.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** 统一短剧条目模型（搜索/榜单/推荐共用）。 */
public class DramaItem {
    private String vid;
    private String seriesId;
    private String title;
    private String subTitle;
    private String cover;
    private String desc;
    private Integer episodeCnt;
    private Long playCnt;
    private String score;
    private Integer duration;
    private Integer rank;
    private String source;

    public static java.util.List<Map<String, Object>> maps(java.util.List<DramaItem> items) {
        java.util.List<Map<String, Object>> out = new java.util.ArrayList<>();
        if (items != null) {
            for (DramaItem it : items) {
                out.add(it.toMap());
            }
        }
        return out;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("vid", vid);
        m.put("seriesId", seriesId);
        m.put("title", title);
        m.put("subTitle", subTitle);
        m.put("cover", cover);
        m.put("desc", desc);
        m.put("episodeCnt", episodeCnt);
        m.put("playCnt", playCnt);
        m.put("score", score);
        m.put("duration", duration);
        m.put("rank", rank);
        m.put("source", source);
        return m;
    }

    public String getVid() { return vid; }
    public void setVid(String vid) { this.vid = vid; }
    public String getSeriesId() { return seriesId; }
    public void setSeriesId(String seriesId) { this.seriesId = seriesId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getSubTitle() { return subTitle; }
    public void setSubTitle(String subTitle) { this.subTitle = subTitle; }
    public String getCover() { return cover; }
    public void setCover(String cover) { this.cover = cover; }
    public String getDesc() { return desc; }
    public void setDesc(String desc) { this.desc = desc; }
    public Integer getEpisodeCnt() { return episodeCnt; }
    public void setEpisodeCnt(Integer episodeCnt) { this.episodeCnt = episodeCnt; }
    public Long getPlayCnt() { return playCnt; }
    public void setPlayCnt(Long playCnt) { this.playCnt = playCnt; }
    public String getScore() { return score; }
    public void setScore(String score) { this.score = score; }
    public Integer getDuration() { return duration; }
    public void setDuration(Integer duration) { this.duration = duration; }
    public Integer getRank() { return rank; }
    public void setRank(Integer rank) { this.rank = rank; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
}
