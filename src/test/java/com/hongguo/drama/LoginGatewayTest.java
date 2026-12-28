package com.hongguo.drama;

import com.hongguo.drama.service.LoginService;
import com.hongguo.drama.service.UserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

/** 登录态 PASS 判据：真实登录凭据（config/login.json）存在时，登录专属接口必须返回真实用户数据。 */
@SpringBootTest
public class LoginGatewayTest {

    @Autowired
    private LoginService login;
    @Autowired
    private UserService userService;

    @Test
    public void loggedInUserInfoMatchesLoginUid() {
        Assumptions.assumeTrue(login.isLoggedIn(), "无登录态（config/login.json 缺失），跳过登录态用例");
        Map<String, Object> me = userService.me();
        Assertions.assertEquals(Boolean.TRUE, me.get("ok"));
        Assertions.assertEquals(Boolean.TRUE, me.get("uidMatches"), "req_id 必须等于登录 uid");
        Assertions.assertNotNull(me.get("nickname"));
        System.out.println(" PASS_LOGIN_ME uid=" + me.get("uid") + " nickname=" + me.get("nickname")
                + " hongguoId=" + me.get("hongguoId"));
    }

    @Test
    public void loggedInSubscribeHistoryWalletReturnCode0() {
        Assumptions.assumeTrue(login.isLoggedIn(), "无登录态（config/login.json 缺失），跳过登录态用例");
        Map<String, Object> sub = userService.subscribe(0, 20);
        Assertions.assertEquals(Boolean.TRUE, sub.get("ok"));
        Assertions.assertNotNull(sub.get("count"));
        Map<String, Object> his = userService.history(0, 20);
        Assertions.assertEquals(Boolean.TRUE, his.get("ok"));
        Assertions.assertNotNull(his.get("total"));
        Map<String, Object> wallet = userService.wallet();
        Assertions.assertEquals(Boolean.TRUE, wallet.get("ok"));
        Map<String, Object> shelf = userService.bookshelf();
        Assertions.assertEquals(Boolean.TRUE, shelf.get("ok"));
        Assertions.assertNotNull(shelf.get("count"));
        System.out.println(" PASS_LOGIN_SUBSCRIBE=" + sub.get("count") + " SHELF=" + shelf.get("count")
                + " HISTORY_TOTAL=" + his.get("total") + " WALLET_COIN=" + wallet.get("coinBalance"));
    }
}
