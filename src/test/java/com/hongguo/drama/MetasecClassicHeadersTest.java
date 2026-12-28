package com.hongguo.drama;

import com.hongguo.drama.sign.MetasecClassicHeaders;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.Assert.*;

/** 经典三头纯算法对拍：与公开 Signer.kt 的独立 Python 移植逐字节一致。 */
public class MetasecClassicHeadersTest {

    @Test
    public void gorgonMatchesReferenceVector() {
        String g = MetasecClassicHeaders.gorgon(
                "device_id=123&iid=456", "abc".getBytes(StandardCharsets.UTF_8), 1800000000, 32768);
        assertEquals(52, g.length());
        assertEquals("840400804001b08257e0d49f6ce452d2c769321638d2bbc1a64d", g);
    }

    @Test
    public void argusAndLadonFormats() {
        // 2026-12-28 真机修正：7.4.9.32 短 Argus = le32(X-Khronos)，与 V5 通用公式一致
        assertEquals("ANJJaw==", MetasecClassicHeaders.argus74932(1800000000));
        assertArrayEquals(new byte[]{0x00, (byte) 0xd2, 0x49, 0x6b},
                Base64.getDecoder().decode(MetasecClassicHeaders.argus74932(1800000000)));
        assertEquals("ANJJaw==", MetasecClassicHeaders.argusV5(1800000000));
        assertEquals("a0nSAA==", MetasecClassicHeaders.ladonV5(1800000000));
        assertEquals("not-emitted-in-74932", MetasecClassicHeaders.NEPTUNE_STATUS);
        assertEquals("not-emitted-in-74932", MetasecClassicHeaders.SOTER_STATUS);
    }
}
