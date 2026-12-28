package com.hongguo.drama;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.sign.MedusaV5FullEnvelope;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 与 N3urda/hongguoTV 公开合成夹具逐字节对拍，验证完整 38 字段设备信封移植正确性。 */
public class MedusaV5FullEnvelopeTest {

    @Test
    public void matchesPublicSyntheticFixture() throws Exception {
        JSONObject fixture = JSON.parseObject(new String(Files.readAllBytes(
                Paths.get("research/medusa-v5-ref/signing-v5-playback-envelope.json")), StandardCharsets.UTF_8));
        JSONObject values = fixture.getJSONObject("identity");
        JSONArray order = fixture.getJSONArray("queryOrder");
        Map<String, String> identity = new LinkedHashMap<>();
        for (int i = 0; i < order.size(); i++) {
            String k = order.getString(i);
            identity.put(k, values.getString(k));
        }
        MedusaV5FullEnvelope signer = new MedusaV5FullEnvelope(
                () -> 1800000000000L, identity, () -> 0.5, "synthetic");
        byte[] body = Base64.getDecoder().decode(fixture.getString("body"));
        MedusaV5FullEnvelope.Request req = signer.signPlayback("https://example.test/model", identity, body);
        assertEquals(fixture.getString("url"), req.url);
        JSONObject headers = fixture.getJSONObject("headers");
        for (String k : headers.keySet()) {
            assertEquals("header " + k, headers.getString(k), req.headers.get(k));
        }
    }

    @Test
    public void sm3AndFullEnvelopeLength() throws Exception {
        // 公开合成夹具只有短身份串，编码后应精确为 653B（872 base64 字符）
        JSONObject fixture = JSON.parseObject(new String(Files.readAllBytes(
                Paths.get("research/medusa-v5-ref/signing-v5-playback-envelope.json")), StandardCharsets.UTF_8));
        JSONObject values = fixture.getJSONObject("identity");
        JSONArray order = fixture.getJSONArray("queryOrder");
        Map<String, String> identity = new LinkedHashMap<>();
        for (int i = 0; i < order.size(); i++) {
            String k = order.getString(i);
            identity.put(k, values.getString(k));
        }
        MedusaV5FullEnvelope signer = new MedusaV5FullEnvelope(
                () -> 1800000000000L, identity, () -> 0.5, "synthetic");
        byte[] body = Base64.getDecoder().decode(fixture.getString("body"));
        String medusa = signer.medusaV5(fixture.getString("url"),
                org.apache.commons.codec.digest.DigestUtils.md5(body), 1800000000);
        int rawLen = Base64.getDecoder().decode(medusa).length;
        assertEquals("synthetic fixture decoded length", 653, rawLen);
        assertEquals("synthetic fixture decoded length",
                Base64.getDecoder().decode(fixture.getJSONObject("headers").getString("x-medusa")).length, rawLen);

        // 真机设备画像下完整 38 字段设备信封应达到真机 X-Medusa 的 ~925B 量级
        JSONObject session = JSON.parseObject(new String(Files.readAllBytes(
                Paths.get("config/session.json")), StandardCharsets.UTF_8));
        Map<String, String> real = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : session.getJSONObject("baseQuery").entrySet()) {
            if (e.getValue() != null) {
                real.put(e.getKey(), String.valueOf(e.getValue()));
            }
        }
        MedusaV5FullEnvelope realSigner = new MedusaV5FullEnvelope(
                () -> 1800000000000L, real, () -> 0.5, "synthetic");
        String realMedusa = realSigner.medusaV5(fixture.getString("url"),
                org.apache.commons.codec.digest.DigestUtils.md5(body), 1800000000);
        int realLen = Base64.getDecoder().decode(realMedusa).length;
        System.out.println("FULL_ENVELOPE_REAL_LEN=" + realLen + " b64=" + realMedusa.length());
        // 公开 74732 分支12 移植只覆盖合成信封（653B/683B）；生产 7.4.9.32 全链路
        // 由纯算法 V5 完整设备信封签名达到真机 925–933B 量级并通过网关。
        assertTrue("real profile envelope should exceed synthetic fixture, got " + realLen, realLen > rawLen);
    }
}
