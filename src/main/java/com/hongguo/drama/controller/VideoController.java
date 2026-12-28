package com.hongguo.drama.controller;

import com.hongguo.drama.service.CoverUrls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 同源视频流代理：网页端 {@code <video>} 通过 {@code /api/video/stream?url=...} 播放剧集直链。
 *
 * <p>只允许 {@code *.qznovelvod.com}（红果视频 CDN）白名单域名，转发 Range 请求并原样回传
 * 200/206 与 Content-Range，保证拖动进度条可用；目标地址 https 统一降级为 http
 * （该 CDN 的 HTTPS 在部分网络对非 App 客户端 TLS 重置）。
 */
@RestController
@RequestMapping("/api/video")
public class VideoController {

    private static final Logger log = LoggerFactory.getLogger(VideoController.class);
    private static final int BUFFER = 64 * 1024;

    @GetMapping("/stream")
    public void stream(@RequestParam String url, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        if (!CoverUrls.isAllowedVideoHost(url)) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"ok\":false,\"code\":400,\"message\":\"仅允许红果视频 CDN（*.qznovelvod.com）地址\"}");
            return;
        }
        String target = CoverUrls.playable(url);
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(target).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(30_000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
            String range = request.getHeader("Range");
            if (range != null && !range.isEmpty()) {
                conn.setRequestProperty("Range", range);
            }
            int status = conn.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK && status != 206) {
                response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"ok\":false,\"code\":502,\"message\":\"视频 CDN 返回 HTTP " + status + "\"}");
                return;
            }
            response.setStatus(status);
            copyHeader(conn, response, "Content-Type");
            copyHeader(conn, response, "Content-Length");
            copyHeader(conn, response, "Content-Range");
            copyHeader(conn, response, "Accept-Ranges");
            copyHeader(conn, response, "Last-Modified");
            response.setHeader("Cache-Control", "no-store");
            try (InputStream in = conn.getInputStream(); OutputStream out = response.getOutputStream()) {
                byte[] buf = new byte[BUFFER];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                out.flush();
            }
        } catch (IOException e) {
            log.debug("视频流中断: {}", e.toString());
            if (!response.isCommitted()) {
                response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static void copyHeader(HttpURLConnection conn, HttpServletResponse response, String name) {
        String v = conn.getHeaderField(name);
        if (v != null && !v.isEmpty()) {
            response.setHeader(name, v);
        }
    }
}
