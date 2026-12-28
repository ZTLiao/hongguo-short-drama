package com.hongguo.drama;

import com.hongguo.drama.config.DeviceProfileService;
import com.hongguo.drama.sign.PureMetasecV5Signer;
import org.junit.Test;

import java.util.Base64;
import java.util.Map;

import static org.junit.Assert.*;

public class PureMetasecV5SignerTest {

    private static DeviceProfileService profile() {
        DeviceProfileService p = new DeviceProfileService();
        try {
            java.lang.reflect.Field f1 = DeviceProfileService.class.getDeclaredField("sessionFile");
            f1.setAccessible(true);
            f1.set(p, "config/session.json");
            java.lang.reflect.Field f2 = DeviceProfileService.class.getDeclaredField("defaultApiHost");
            f2.setAccessible(true);
            f2.set(p, "api5-normal-sinfonlinea.fqnovel.com");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        p.init();
        return p;
    }

    @Test
    public void selfTestProducesPureAlgorithmHeaders() {
        DeviceProfileService profile = profile();
        PureMetasecV5Signer signer = new PureMetasecV5Signer(profile);
        Map<String, Object> health = signer.selfTest();
        assertEquals(Boolean.TRUE, health.get("valid"));
        assertEquals("pure-algorithm-v04.10.03", health.get("backend"));
        assertTrue(((Integer) health.get("medusaRawBytes")) >= 600);
        assertEquals(Boolean.TRUE, health.get("rticketJitter"));
        assertEquals(Boolean.TRUE, health.get("classicHeaders"));
        assertTrue(((java.util.List<?>) health.get("headerNames")).contains("X-Argus"));
        assertTrue(((java.util.List<?>) health.get("headerNames")).contains("X-Gorgon"));
        assertTrue(((java.util.List<?>) health.get("headerNames")).contains("X-Ladon"));
    }

    @Test
    public void signAlignsTicketAndStub() {
        DeviceProfileService profile = profile();
        PureMetasecV5Signer signer = new PureMetasecV5Signer(profile);
        String url = "https://" + profile.getApiHost()
                + "/novel/player/multi_video_model/player/v1?" + profile.getBaseQueryRaw();
        byte[] payload = "{\"test\":1}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        PureMetasecV5Signer.Signed s = signer.sign(url, payload);
        assertTrue(s.url.contains("_rticket=" + s.ticket));
        assertEquals(s.ticket, s.headers.get("x-ss-req-ticket"));
        assertEquals(32, s.headers.get("x-ss-stub").length());
        assertNotNull(Base64.getDecoder().decode(s.headers.get("X-Medusa")));
        assertNotNull(Long.parseLong(s.headers.get("X-Khronos")) > 0 ? s.headers.get("X-Helios") : null);
    }
}
