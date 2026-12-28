package com.hongguo.drama.controller;

import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.config.DeviceProfileService;
import com.hongguo.drama.model.FeedResult;
import com.hongguo.drama.service.LoginService;
import com.hongguo.drama.service.PlaylistService;
import com.hongguo.drama.service.RankService;
import com.hongguo.drama.service.RecommendService;
import com.hongguo.drama.service.SearchService;
import com.hongguo.drama.service.SessionService;
import com.hongguo.drama.service.UserService;
import com.hongguo.drama.sign.PureMetasecV5Signer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** 红果短剧纯服务端 REST 入口。 */
@RestController
@RequestMapping("/api")
public class HongguoController {

    private final PureMetasecV5Signer signer;
    private final DeviceProfileService profile;
    private final SessionService sessionService;
    private final SearchService searchService;
    private final RankService rankService;
    private final RecommendService recommendService;
    private final PlaylistService playlistService;
    private final LoginService loginService;
    private final UserService userService;

    public HongguoController(PureMetasecV5Signer signer, DeviceProfileService profile,
                             SessionService sessionService, SearchService searchService,
                             RankService rankService, RecommendService recommendService,
                             PlaylistService playlistService, LoginService loginService,
                             UserService userService) {
        this.signer = signer;
        this.profile = profile;
        this.sessionService = sessionService;
        this.searchService = searchService;
        this.rankService = rankService;
        this.recommendService = recommendService;
        this.playlistService = playlistService;
        this.loginService = loginService;
        this.userService = userService;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> selfTest = signer.selfTest();
        boolean ok = Boolean.TRUE.equals(selfTest.get("valid"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", ok);
        out.put("signBackend", "pure-algorithm-v04.10.03");
        out.put("signatureValid", ok);
        out.put("signature", selfTest);
        out.put("login", loginService.status());
        out.put("profile", profile.sanitizedSummary());
        return out;
    }

    @GetMapping("/health/sign-test")
    public Map<String, Object> signTest() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pureV5", signer.selfTest());
        return out;
    }

    @GetMapping("/login/status")
    public Map<String, Object> loginStatus() {
        return loginService.status();
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody String body) {
        return loginService.login(JSONObject.parseObject(body));
    }

    @PostMapping("/login/sms/send")
    public Map<String, Object> loginSmsSend(@RequestBody String body) {
        JSONObject req = body == null || body.trim().isEmpty() ? new JSONObject() : JSONObject.parseObject(body);
        return loginService.sendSmsCode(req.getString("mobile"));
    }

    @PostMapping("/login/sms/verify")
    public Map<String, Object> loginSmsVerify(@RequestBody String body) {
        JSONObject req = body == null || body.trim().isEmpty() ? new JSONObject() : JSONObject.parseObject(body);
        return loginService.loginBySms(req.getString("mobile"), req.getString("code"),
                req.getString("mobileTicket"));
    }

    @PostMapping("/login/refresh")
    public Map<String, Object> loginRefresh() {
        return loginService.refresh();
    }

    @PostMapping("/login/logout")
    public Map<String, Object> logout() {
        return loginService.logout();
    }

    @GetMapping("/session/status")
    public Map<String, Object> sessionStatus() {
        return sessionService.status();
    }

    @PostMapping("/session/update")
    public Map<String, Object> sessionUpdate(@RequestBody(required = false) String body) {
        return sessionService.update(body == null || body.trim().isEmpty() ? new JSONObject() : JSONObject.parseObject(body));
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        return userService.me();
    }

    @GetMapping("/subscribe")
    public Map<String, Object> subscribe(@RequestParam(defaultValue = "0") int offset,
                                         @RequestParam(defaultValue = "20") int limit) {
        return userService.subscribe(offset, limit);
    }

    @GetMapping("/bookshelf")
    public Map<String, Object> bookshelf() {
        return userService.bookshelf();
    }

    @GetMapping("/history")
    public Map<String, Object> history(@RequestParam(defaultValue = "0") int offset,
                                       @RequestParam(defaultValue = "20") int limit) {
        return userService.history(offset, limit);
    }

    @GetMapping("/wallet")
    public Map<String, Object> wallet() {
        return userService.wallet();
    }

    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam(defaultValue = "") String q,
                                      @RequestParam(defaultValue = "20") int limit) {
        return searchService.search(q, limit);
    }

    @GetMapping("/rank")
    public Map<String, Object> rank(@RequestParam(defaultValue = "recommend") String board,
                                    @RequestParam(defaultValue = "0") int offset,
                                    @RequestParam(defaultValue = "20") int limit) {
        FeedResult r = rankService.rank(board, offset, limit);
        return r.toMap();
    }

    @GetMapping("/recommend/filters")
    public Map<String, Object> recommendFilters() {
        return recommendService.filters();
    }

    @GetMapping("/recommend")
    public Map<String, Object> recommend(@RequestParam(required = false) String sort,
                                         @RequestParam(required = false) String theme,
                                         @RequestParam(required = false) String gender,
                                         @RequestParam(required = false) String days,
                                         @RequestParam(required = false) String setting,
                                         @RequestParam(required = false) String background,
                                         @RequestParam(defaultValue = "0") int offset,
                                         @RequestParam(defaultValue = "20") int limit) {
        Map<String, String> f = new LinkedHashMap<>();
        put(f, "sort", sort);
        put(f, "theme", theme);
        put(f, "gender", gender);
        put(f, "days", days);
        put(f, "setting", setting);
        put(f, "background", background);
        return recommendService.recommend(f, offset, limit).toMap();
    }

    @GetMapping("/playlist")
    public Map<String, Object> playlist(@RequestParam String seriesId,
                                        @RequestParam(defaultValue = "200") int limit) {
        return playlistService.playlist(seriesId, limit);
    }

    @GetMapping("/playlist/tracks")
    public Map<String, Object> tracks(@RequestParam(required = false) String seriesId,
                                      @RequestParam(required = false) String vids,
                                      @RequestParam(defaultValue = "5") int limit) {
        return playlistService.tracks(seriesId, vids, limit);
    }

    private static void put(Map<String, String> m, String k, String v) {
        if (v != null && !v.trim().isEmpty()) {
            m.put(k, v.trim());
        }
    }
}
