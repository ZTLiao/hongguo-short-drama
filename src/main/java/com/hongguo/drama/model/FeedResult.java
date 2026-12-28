package com.hongguo.drama.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 搜索/榜单/推荐统一分页结果。 */
public class FeedResult {
    private final List<DramaItem> items;
    private final String source;
    private final boolean signed;
    private final boolean hasMore;
    private final Integer nextOffset;
    private final Map<String, Object> extra;

    public FeedResult(List<DramaItem> items, String source, boolean signed,
                      boolean hasMore, Integer nextOffset, Map<String, Object> extra) {
        this.items = items;
        this.source = source;
        this.signed = signed;
        this.hasMore = hasMore;
        this.nextOffset = nextOffset;
        this.extra = extra;
    }

    public List<DramaItem> getItems() { return items; }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("code", 0);
        out.put("count", items.size());
        out.put("source", source);
        out.put("signed", signed);
        out.put("hasMore", hasMore);
        out.put("nextOffset", nextOffset);
        out.put("items", DramaItem.maps(items));
        if (extra != null && !extra.isEmpty()) {
            out.put("extra", extra);
        }
        return out;
    }
}
