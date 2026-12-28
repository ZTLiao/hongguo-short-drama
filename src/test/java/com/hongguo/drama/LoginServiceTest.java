package com.hongguo.drama;

import com.hongguo.drama.service.LoginService;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class LoginServiceTest {

    @Test
    public void attachesCredentialsOnlyToSearchRankRecommend() {
        LoginService svc = new LoginService() {
            @Override
            public boolean isLoggedIn() {
                return true;
            }
        };
        // 通过反射注入内存态，避免写盘污染 config/login.json
        try {
            java.lang.reflect.Field f = LoginService.class.getDeclaredField("state");
            f.setAccessible(true);
            com.alibaba.fastjson.JSONObject o = new com.alibaba.fastjson.JSONObject(true);
            o.put("cookie", "sessionid=test_token");
            o.put("x-tt-token", "tt_token_value");
            f.set(svc, o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }

        for (String path : new String[]{
                "/reading/bookapi/search/suggest/v", "/reading/bookapi/search/tab/v",
                "/reading/bookapi/bookmall/cell/change/v", "/reading/bookapi/bookmall/tab/v",
                "/reading/user/info/v", "/reading/user/subscribe/list/v0/",
                "/reading/bookapi/read_history/list/v", "/reading/user/wallet/account/info/v",
                "/reading/bookapi/bookshelf/video/list/v"}) {
            Map<String, String> h = new LinkedHashMap<>();
            svc.apply(h, path);
            assertEquals("cookie on " + path, "sessionid=test_token", h.get("cookie"));
            assertEquals("x-tt-token on " + path, "tt_token_value", h.get("x-tt-token"));
        }
        for (String path : new String[]{
                "/novel/player/multi_video_detail/v1/", "/novel/player/multi_video_model/player/v1"}) {
            Map<String, String> h = new LinkedHashMap<>();
            svc.apply(h, path);
            assertNull("no cookie on " + path, h.get("cookie"));
            assertNull("no x-tt-token on " + path, h.get("x-tt-token"));
        }
    }

    @Test
    public void xorHexMatchesPassportSdkEncryptWithXor() {
        // StringUtils.encryptWithXor：UTF-8 字节逐字节 XOR 5 后大写？——实际为小写 hex
        assertEquals("343d3d343c36313630333c",
                com.hongguo.drama.service.LoginService.xorHex("18819343569"));
        assertEquals("3434", com.hongguo.drama.service.LoginService.xorHex("11"));
    }

    @Test
    public void guestRejectedByLoginOnlyEndpoints() {
        LoginService guest = new LoginService() {
            @Override
            public boolean isLoggedIn() {
                return false;
            }
        };
        com.hongguo.drama.service.UserService user =
                new com.hongguo.drama.service.UserService(null, guest, new com.hongguo.drama.service.CacheService());
        for (Runnable call : new Runnable[]{user::me, user::wallet, user::bookshelf, () -> user.subscribe(0, 20),
                () -> user.history(0, 20)}) {
            try {
                call.run();
                fail("游客态必须拒绝登录专属接口");
            } catch (IllegalStateException expected) {
                assertTrue(expected.getMessage().contains("需要登录"));
            }
        }
    }

    @Test
    public void guestServiceRejectsEmptyCredentials() {
        LoginService svc = new LoginService();
        try {
            svc.login(new com.alibaba.fastjson.JSONObject());
            fail("空凭据必须拒绝");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("cookie"));
        }
    }

    @Test
    public void smsLoginRejectsInvalidMobile() {
        LoginService svc = new LoginService();
        try {
            svc.sendSmsCode("12345");
            fail("非法手机号必须拒绝");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("手机号"));
        }
        try {
            svc.loginBySms("12345", "123456", "ticket");
            fail("非法手机号必须拒绝");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("手机号"));
        }
    }
}
