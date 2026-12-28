package com.hongguo.drama.sign;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * metasec 经典三头纯算法实现：X-Argus / X-Gorgon / X-Ladon。
 *
 * <p>移植自公开 GPL-3.0 实现 {@code research/medusa-v5-ref/Signer.kt}（N3urda/hongguoTV V5），
 * 并补充 7.4.9.32 真机实测的短 Argus 公式（{@code docs/algorithms/SEVEN_HEADERS_SPEC.md} §6.8）。
 *
 * <p>{@code X-Neptune} / {@code X-Soter} 在 7.4.9.32 真机不发送（旧版 6.8.1.32 为 12/120 字符诊断头），
 * 无公开生成算法，故不伪造输出；见 {@link #NEPTUNE_STATUS} / {@link #SOTER_STATUS}。
 */
public final class MetasecClassicHeaders {

    public static final String NEPTUNE_STATUS = "not-emitted-in-74932";
    public static final String SOTER_STATUS = "not-emitted-in-74932";

    private MetasecClassicHeaders() {
    }

    /** V5 通用 4B Argus：le32(ts) 的 base64。 */
    public static String argusV5(int ts) {
        return Base64.getEncoder().encodeToString(le32(ts));
    }

    /** V5 通用 4B Ladon：be32(ts) 的 base64。 */
    public static String ladonV5(int ts) {
        return Base64.getEncoder().encodeToString(be32(ts));
    }

    /**
     * 红果 7.4.9.32 真机短 Argus（4B base64）= {@code le32(X-Khronos)}，K=X-Khronos。
     *
     * <p>2026-12-28 真机（TrebleDroid Android 13 / armeabi-v7a）抓包修正：
     * 旧公式 {@code [K & 0xff, (K >> 8) & 0xff, 0x30, 0x6b]} 是对 MuMu 样本时间戳第 3 字节
     * 恰为 0x30 的过拟合；真机 K=0x6b3203aa 时 X-Argus 解码为 {@code aa 03 32 6b} = le32(K)。
     */
    public static String argus74932(int ts) {
        return argusV5(ts);
    }

    /** 52 字符 hex 的 X-Gorgon（与 Signer.kt gorgon() 逐字节一致）。 */
    public static String gorgon(String query, byte[] body, int ts, int random) {
        byte[] md5Query = md5(utf8(query));
        byte[] md5Body = body == null ? new byte[16] : md5(body);
        byte[] input = new byte[20];
        System.arraycopy(md5Query, 0, input, 0, 4);
        System.arraycopy(md5Body, 0, input, 4, 4);
        // input[8..11] 全零
        System.arraycopy(le32(67503104), 0, input, 12, 4);
        System.arraycopy(be32(ts), 0, input, 16, 4);

        int[] key = new int[]{0x4a, 0x40, 0x16, (random >>> 8) & 255, 0x47, 0x6c, 1, random & 255};
        int[] s = new int[256];
        for (int i = 0; i < 256; i++) {
            s[i] = i;
        }
        int j = 0;
        for (int i = 0; i < 256; i++) {
            j = (j + s[i] + key[i % 8]) & 255;
            int tmp = s[i];
            s[i] = s[j];
            s[j] = tmp;
        }
        j = 0;
        byte[] out = new byte[input.length];
        for (int n = 0; n < input.length; n++) {
            int i = n + 1;
            j = (j + s[i & 255]) & 255;
            int y = s[j & 255];
            s[i & 255] = y;
            out[n] = (byte) ((input[n] & 255) ^ s[(y + y) & 255]);
        }
        for (int i = 0; i < out.length; i++) {
            int v = out[i] & 255;
            int value = ((v >>> 4) | (v << 4)) & 255;
            int next = out[(i + 1) % out.length] & 255;
            int reversed = Integer.reverse((next ^ value) & 255) >>> 24;
            out[i] = (byte) (~(reversed ^ 20));
        }
        byte[] prefix = new byte[]{
                (byte) 0x84, (byte) 0x04,
                (byte) (random & 255), (byte) ((random >>> 8) & 255),
                (byte) 0x40, (byte) 0x01
        };
        byte[] all = new byte[prefix.length + out.length];
        System.arraycopy(prefix, 0, all, 0, prefix.length);
        System.arraycopy(out, 0, all, prefix.length, out.length);
        return hexLower(all);
    }

    private static byte[] le32(int n) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array();
    }

    private static byte[] be32(int n) {
        return ByteBuffer.allocate(4).putInt(n).array();
    }

    private static byte[] utf8(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static byte[] md5(byte[] data) {
        try {
            return MessageDigest.getInstance("MD5").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException("MD5 不可用", e);
        }
    }

    private static String hexLower(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(String.format("%02x", x & 255));
        }
        return sb.toString();
    }
}
