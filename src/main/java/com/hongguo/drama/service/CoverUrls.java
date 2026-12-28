package com.hongguo.drama.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 浏览器可用化改写：
 * <ul>
 *   <li>封面：上游返回签名 HEIC（Chrome/Firefox 无法解码），同一对象在 {@code p3-novel.byteimg.com}
 *       有公开 JPEG 缩略图模板（{@code ~tplv-shrink:640:0.image}），改写后可直接 {@code <img>} 显示。</li>
 *   <li>播放直链：{@code *.qznovelvod.com} 的 HTTPS 在部分网络对非 App 客户端 TLS 重置，
 *       同对象走明文 HTTP 可正常 206 分段播放；网页端统一经 {@code /api/video/stream} 同源代理。</li>
 * </ul>
 */
public final class CoverUrls {

    private static final Pattern NOVEL_PIC = Pattern.compile("/novel-pic/([0-9a-fA-F]{32})");
    private static final String JPEG_TEMPLATE = "https://p3-novel.byteimg.com/novel-pic/%s~tplv-shrink:640:0.image";

    private CoverUrls() {
    }

    /** 把签名 HEIC 封面改写为同对象 JPEG 缩略图；非 HEIC 或无法解析哈希的原样返回。 */
    public static String cover(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        if (!url.contains("/novel-pic/")) {
            return url;
        }
        String lower = url.toLowerCase();
        if (lower.contains(".heic") || lower.contains("image/heic")) {
            Matcher m = NOVEL_PIC.matcher(url);
            if (m.find()) {
                return String.format(JPEG_TEMPLATE, m.group(1));
            }
        }
        return url;
    }

    /** 播放直链 http 化（仅对 qznovelvod 视频 CDN 生效）。 */
    public static String playable(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        if (url.startsWith("https://") && url.contains(".qznovelvod.com/")) {
            return "http://" + url.substring("https://".length());
        }
        return url;
    }

    /** 视频流代理白名单：仅允许已知的视频 CDN 域名。 */
    public static boolean isAllowedVideoHost(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase();
        if (!(lower.startsWith("http://") || lower.startsWith("https://"))) {
            return false;
        }
        int schemeEnd = lower.indexOf("://") + 3;
        int slash = lower.indexOf('/', schemeEnd);
        String host = slash > 0 ? lower.substring(schemeEnd, slash) : lower.substring(schemeEnd);
        int colon = host.indexOf(':');
        if (colon > 0) {
            host = host.substring(0, colon);
        }
        return host.endsWith(".qznovelvod.com");
    }
}
