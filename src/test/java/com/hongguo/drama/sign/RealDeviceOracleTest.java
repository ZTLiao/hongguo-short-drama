package com.hongguo.drama.sign;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.junit.Assume;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 真机 oracle 对拍：2026-12-28 红果 7.4.9.32（TrebleDroid Android 13 / armeabi-v7a 真机）
 * 抓到的 /reading/bookapi/bookmall/tab/v 请求。本地存在 logs/real_device_medusa.json 时执行，
 * 否则跳过（真机抓包不入库）。
 *
 * <p>对拍结论：真机 X-Argus = le32(X-Khronos)（4B base64）；X-Medusa 明文 f14 = sm3(query) 前 6 字节；
 * X-Helios 为 36B（可用 verify_helios 算法 + 明文随机数逐字节复算）；X-Gorgon 为 52 hex。
 * 真机不强制 hashF13 branch 12（本样本 branch=3，MuMu 样本覆盖 0..15），
 * 服务端实现是 branch-12 专用 + 抖动 _rticket 命中，故此处只校验 sm3(query) 一致性。
 */
public class RealDeviceOracleTest {

    private static final String FIXTURE = "logs/real_device_medusa.json";

    private static JSONObject fixture() throws Exception {
        Assume.assumeTrue("真机抓包夹具不存在，跳过", Files.exists(Paths.get(FIXTURE)));
        return JSON.parseObject(new String(Files.readAllBytes(Paths.get(FIXTURE)), StandardCharsets.UTF_8));
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x & 255));
        }
        return sb.toString();
    }

    @Test
    public void sm3QueryMatchesRealDeviceF14() throws Exception {
        JSONObject fx = fixture();
        String oracleF14 = fx.getString("f14");
        Assume.assumeTrue("夹具缺少 f14 明文（tools/decrypt_medusa_v5.py 解出后写入）", oracleF14 != null);
        String url = fx.getString("url");
        String query = url.substring(url.indexOf('?') + 1);
        byte[] sm3Query = MedusaV5FullEnvelope.sm3(query.getBytes(StandardCharsets.UTF_8));
        assertEquals(oracleF14, hex(java.util.Arrays.copyOf(sm3Query, 6)));
    }

    @Test
    public void classicHeadersMatchRealDevice() throws Exception {
        JSONObject fx = fixture();
        JSONObject h = fx.getJSONObject("headers");
        int ts = Integer.parseInt(h.getString("X-Khronos"));
        // 真机 X-Argus = le32(X-Khronos) 的 4B base64（此前 [K&ff,(K>>8)&ff,0x30,0x6b] 是时间戳第 3 字节恰为 0x30 的过拟合）
        assertEquals(h.getString("X-Argus"), Base64.getEncoder().encodeToString(
                new byte[]{(byte) ts, (byte) (ts >>> 8), (byte) (ts >>> 16), (byte) (ts >>> 24)}));
        assertEquals(h.getString("X-Argus"), MetasecClassicHeaders.argus74932(ts));
        assertEquals(36, Base64.getDecoder().decode(h.getString("X-Helios")).length);
        assertEquals(52, h.getString("X-Gorgon").length());
        assertTrue(h.getString("X-Medusa").length() > 1000);
    }
}
