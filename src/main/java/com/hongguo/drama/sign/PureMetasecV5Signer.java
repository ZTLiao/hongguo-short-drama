package com.hongguo.drama.sign;

import com.hongguo.drama.config.DeviceProfileService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 红果 v04.10.03 纯算法签名器：X-Khronos / X-Helios / X-Medusa / X-Argus / X-Gorgon / X-Ladon
 * 全由 Java 计算，零 native 模拟器 / 零 MuMu / 零 Frida。通过微调 _rticket 命中 hashF13 mobileV5 branch 12。
 *
 * <p>实测依据（2026-12-27）：纯算法 683B X-Medusa 在 search/suggest、multi_video_detail、
 * multi_video_model 三处真实网关均返回 code=0，服务端不强校验 X-Argus/X-Gorgon/X-Ladon；
 * 经典三头按公开 V5 规范补齐，以覆盖要求完整 metasec 头集的网关。
 */
@Component
public class PureMetasecV5Signer {

    private final DeviceProfileService profile;
    private final AtomicLong signCount = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();

    @Value("${hongguo.sign.classic-headers:true}")
    private boolean classicHeaders = true;

    private volatile MedusaV5FullEnvelope envelope;
    private volatile String envelopeIdentityKey;

    public PureMetasecV5Signer(DeviceProfileService profile) {
        this.profile = profile;
        this.envelope = new MedusaV5FullEnvelope(profile.getBaseQuery());
        this.envelopeIdentityKey = profile.getIdentityKey();
    }

    /** 设备画像轮换后重建信封，保证 Medusa 明文 f5 device_id 与 URL 同源。 */
    private MedusaV5FullEnvelope envelope() {
        String key = profile.getIdentityKey();
        MedusaV5FullEnvelope cur = envelope;
        if (cur == null || !key.equals(envelopeIdentityKey)) {
            synchronized (this) {
                if (envelope == null || !key.equals(envelopeIdentityKey)) {
                    envelope = new MedusaV5FullEnvelope(profile.getBaseQuery());
                    envelopeIdentityKey = key;
                }
                cur = envelope;
            }
        }
        return cur;
    }

    public static final class Signed {
        public final String url;
        public final String ticket;
        public final Map<String, String> headers;

        public Signed(String url, String ticket, Map<String, String> headers) {
            this.url = url;
            this.ticket = ticket;
            this.headers = headers;
        }
    }

    /** 对完整 URL 与待发 body 生成纯算法签名，并同步微调 _rticket / x-ss-req-ticket。 */
    public Signed sign(String url, byte[] payload) {
        try {
            MedusaV5FullEnvelope env = envelope();
            byte[] md5 = payload == null ? new byte[16]
                    : MessageDigest.getInstance("MD5").digest(payload);
            int ts = (int) (System.currentTimeMillis() / 1000);
            int q = url.indexOf('?');
            if (q < 0) {
                throw new IllegalArgumentException("签名 URL 缺少 query: " + url);
            }
            String head = url.substring(0, q + 1);
            String query = url.substring(q + 1);
            long t0 = System.currentTimeMillis();
            String chosenQuery = null;
            long ticket = t0;
            for (int i = 0; i < 1024; i++) {
                long cand = t0 + i;
                String cq = query.replaceFirst("_rticket=\\d+", "_rticket=" + cand);
                if (env.branch(cq, md5, ts) == 0) {
                    chosenQuery = cq;
                    ticket = cand;
                    break;
                }
            }
            if (chosenQuery == null) {
                throw new IllegalStateException("无法命中 hashF13 mobileV5 branch 12");
            }
            String signedUrl = head + chosenQuery;
            String medusa = env.medusaV5(signedUrl, md5, ts);
            Map<String, String> h = new LinkedHashMap<>();
            h.put("X-Khronos", String.valueOf(ts));
            h.put("X-Helios", env.helios(ts));
            h.put("X-Medusa", medusa);
            if (classicHeaders) {
                int random = ThreadLocalRandom.current().nextInt(65536);
                h.put("X-Argus", MetasecClassicHeaders.argus74932(ts));
                h.put("X-Ladon", MetasecClassicHeaders.ladonV5(ts));
                h.put("X-Gorgon", MetasecClassicHeaders.gorgon(chosenQuery, payload, ts, random));
            }
            h.put("x-ss-stub", hexUpper(md5));
            h.put("x-ss-req-ticket", String.valueOf(ticket));
            signCount.incrementAndGet();
            failures.set(0);
            return new Signed(signedUrl, String.valueOf(ticket), h);
        } catch (RuntimeException e) {
            failures.incrementAndGet();
            throw e;
        } catch (Exception e) {
            failures.incrementAndGet();
            throw new IllegalStateException("纯算法 V5 签名失败", e);
        }
    }

    public Map<String, Object> selfTest() {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            String url = "https://" + profile.getApiHost()
                    + "/reading/bookapi/search/suggest/v?" + profile.getBaseQueryRaw();
            Signed s = sign(url, null);
            byte[] raw = Base64.getDecoder().decode(s.headers.get("X-Medusa"));
            boolean valid = s.headers.containsKey("X-Helios")
                    && s.headers.containsKey("X-Khronos")
                    && raw.length > 600
                    && s.headers.get("x-ss-req-ticket").equals(s.ticket);
            if (classicHeaders) {
                valid = valid && s.headers.get("X-Argus").length() == 8
                        && s.headers.get("X-Ladon").length() == 8
                        && s.headers.get("X-Gorgon").length() == 52;
            }
            out.put("valid", valid);
            out.put("backend", "pure-algorithm-v04.10.03");
            out.put("headerNames", new java.util.ArrayList<>(s.headers.keySet()));
            out.put("classicHeaders", classicHeaders);
            out.put("neptuneStatus", MetasecClassicHeaders.NEPTUNE_STATUS);
            out.put("soterStatus", MetasecClassicHeaders.SOTER_STATUS);
            out.put("medusaRawBytes", raw.length);
            out.put("signCount", signCount.get());
            out.put("consecutiveFailures", failures.get());
            out.put("rticketJitter", s.url.contains("_rticket=" + s.ticket));
        } catch (Exception e) {
            out.put("valid", false);
            out.put("error", e.getMessage());
        }
        return out;
    }

    public long getSignCount() {
        return signCount.get();
    }

    private static String hexUpper(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02X", x & 255));
        return sb.toString();
    }
}
