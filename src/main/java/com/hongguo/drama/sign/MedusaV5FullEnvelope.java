package com.hongguo.drama.sign;

import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 红果 v04.10.03 完整 38 字段设备信封的 Medusa V5 / Helios 纯服务端签名器。
 *
 * <p>来源：{@code research/medusa-v5-ref/Signer.kt}（N3urda/hongguoTV b993185，GPL-3.0-only），
 * 按其公开合成夹具 {@code signing-v5-playback-envelope.json} 逐字节对拍移植为 Java 11 零额外依赖实现
 * （SM3 内联，避免引入 BouncyCastle）。
 *
 * <p>关键差异：早期 native guest 因激活态不完整，只产出 14 字段精简 env.device 信封（X-Medusa 818–825B），
 * 而播放网关要求完整 36 个已填充设备字段（至字段 38）+ 字段 16 deviceToken + 字段 21=369
 * + 全零 8B flags（X-Medusa 923–929B），差额约 104B。本类直接按完整设备信封构造明文并由
 * 原生同款 xmxor / SM3 / AesV3(v5) 链路封装，非拼接/伪造输出。
 */
public final class MedusaV5FullEnvelope {

    static final byte[] MAGIC = hex("2d4b4fca49750d433fb5ae2c226dcc56");
    static final String LICENSE = "646637794";
    private static final int FIELD21 = 369;
    static final byte[] SIGN_KEY = hex("b23c2a470a20d105dc3f8c4438f8272ed46d6c89ffdcdedd5108698d26e9489d");
    private static final byte[] SBOX = hex(
            "53290fe9e51f316f90f74a7e034d367784ab49237cd0135cdc632c322fd3be0e2624a417ecd9151a7ff64f60730a87f9445ec6ada2f865d22b696c4188f24c0d"
                    + "f37b75510b939f6bc2fe6883e68bc8c722181ba0bdb08c9871b50c9a16b46eea8eed20ba4b8a14e0fcf1468dbbef05a93e5a9d7dcf06898635c1fd99f5de287a"
                    + "80c594daaab19b6279fbd75070cb52eb2555c456e39e7839853874e2f0013ac0b64742d8ca10e4b79c955de8b843ce4ed464a6a72ed508091c92e7b3eedd1e1d"
                    + "d12afac321618fa3d65f9167c982f43d66a53c6a1997585b346dbf9672ff37cdbc073b2dae11453304df00815476b2a13fccdb30b957a8acafe1274002485912"
                    + "38922563e36406d37a24100b7902a028044e218453c2a399199c9d13dc40c55ba67e502273850ebdc1a2e2188b8f2d9e3cb909b8c46a2a9f4a6dd93007eafa65"
                    + "b7b3a881aa908cc74f0ad76bbbb58617c37012ca05a469fd44e62eecf1e4272ce860c0ae5eadf99b20d8f0234174006f3f110d7657d01645d4eff8f71471cbfe"
                    + "1cb2f52648727bf3c9de55153e031b4d61757db63dbf7782eeafe9018a8891362fb14759ac32bab03b349aeb5a377c5156be4c8dfbe13a684bda39cf836697c8"
                    + "94545fe0f2491acea9fc6252f4ff1e0fe72bd2df6e67a7f635e5bcc6d1a5dd951d89960887a18eb40c785cdb1f80ed42299333ab98cdd67f316cd54346585dcc"
                    + "d759fb722789b08807cc0fda293f7e5e1819bb0353517020b31d3d00374952bea2c421e862040a9ec892a05b266b7a0d0cc316f483b81af39715657ffe32ad8d"
                    + "e0c13077646035236ee5363e5f900e9a7cf850a81cd9960b6df73317226f99eaa6fff15cec34acb98246639b918ab2851466a7cdfc4ad1b52c2ae95a58d3734e"
                    + "47ddd5b7560193f644ef9c408b7dee39b4d6aabf4de761e3252d4c7ba3843187745d55e6a5db05d42b45caed43c0c5d0b64bfa9d94a4a9d8f2f0e1a108dcfd28"
                    + "8fd2bc1fc7bd675412138169cb09249875ba3b68cfb11180afae104fc9789571c6dfce02413886796ae21e3c488cc21b9f423a066c2eabf98e2fdeeb5776e4f5"
                    + "d09a515ba58cbbab3e37b09fd4f6d9244df80512e84cd7956be301cf64f1429d58577cc241f3a2c655144f81aaf95a4e108da894b38970561ae9002619fbbac9"
                    + "1fa922ed202bfc62cb08e0de2a7f3631435f8b47c8a3c563b4db4071ce74c46da6fa696a9e282d1e825d663b93bfd56c48dce1884bb10fccea063929f746443f"
                    + "d830a4232e53da21a1f2d1bdfebc3a02c10a1b8ad31d04fd616590d272ac737e98eb33af60528716bee78ec0ee8699031177277d9cff32542c67caf5f4459168"
                    + "1335ae0e178f3409a7803db83892dde5b9b7f0c750e24aef077badd678a09b850b84ec1597e4963cb5e675df1c0d6fb618496ecd76c35c798325590c2fb27a5e");

    private static final int[] HASH_TABLE = {
            0xebb64faf, 0x07aadcc2, 0xcf3187bf, 0xe01138ff, 0x6d0bfcff, 0x5a30a3be, 0xb41ad638, 0x34180eb8,
            0xf233eb6f, 0xb1a584cc, 0xccc30dc7, 0x47d1db51, 0xd55653de, 0x70a84fa1, 0x57473c12, 0xf76f0288,
            0x2c077f0a, 0xda0dcad0, 0xfbb86f6c, 0xfdc4cf00, 0x688a020d, 0xe676c6a6, 0x8cd6338b, 0x1a3c8d0e,
            0xcce8b06b, 0x6ad0ed0b, 0xa0522717, 0xdc71ac83, 0x2285db71, 0xd5b4dda6, 0x736f8650, 0x6560306c,
            0x617ce2a6, 0xe423417e, 0x0a40e143, 0x544e4032, 0x88dffb2a, 0x716c1ae0, 0x4c467a88, 0x05b23bb3,
            0xe1d0b866, 0xbaa3dcb8, 0xae3374d3, 0xc3381a50, 0x1702f75b, 0xfe6da368, 0xf0b4cf48, 0x4e0ffbb8,
            0x72aad10d, 0x26c53a3d, 0xf2bce0f6, 0xb4557581, 0x4a257fdd, 0x8c3182a2, 0xab0b3b86, 0x3d5dfb14,
            0x4f103634, 0xd37b52d7, 0x444eff16, 0xeb0a33d1, 0x6ca86f6e, 0x00284ba7, 0x08387cfa, 0x5fb37586
    };

    private final LongSupplier clock;
    private final Map<String, String> identity;
    private final Supplier<Double> random;
    private final String processNonce;
    private final String deviceToken;
    private final long processStarted;

    public MedusaV5FullEnvelope(Map<String, String> identity) {
        this(System::currentTimeMillis, identity, Math::random, newNonce());
    }

    /** 确定性构造，用于与公开合成夹具逐字节对拍。 */
    public MedusaV5FullEnvelope(LongSupplier clock, Map<String, String> identity,
                                Supplier<Double> random, String processNonce) {
        this.clock = clock;
        this.identity = identity;
        this.random = random;
        this.processNonce = processNonce;
        this.deviceToken = processNonce.length() == 25 && processNonce.startsWith("A")
                ? processNonce
                : "A" + (processNonce + "AAAAAAAAAAAAAAAAAAAAAAAA").substring(0, 24);
        this.processStarted = clock.getAsLong();
    }

    public static String newNonce() {
        byte[] b = new byte[18];
        new java.security.SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    public static final class Request {
        public final String url;
        public final Map<String, String> headers;

        public Request(String url, Map<String, String> headers) {
            this.url = url;
            this.headers = headers;
        }
    }

    private int rand() {
        return (int) (long) (random.get() * 4294967296.0);
    }

    static int u(byte b) {
        return b & 0xff;
    }

    static byte[] varint(long value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long n = value;
        while (n > 127) {
            out.write((int) ((n & 127) | 128));
            n >>>= 7;
        }
        out.write((int) n);
        return out.toByteArray();
    }

    static final class Field {
        final int tag;
        final Object value;
        final String type;

        Field(int tag, Object value, String type) {
            this.tag = tag;
            this.value = value;
            this.type = type;
        }
    }

    static Field f(int tag, Object value) {
        return new Field(tag, value, "string");
    }

    static Field f(int tag, Object value, String type) {
        return new Field(tag, value, type);
    }

    static byte[] proto(Field... fields) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Field field : fields) {
            if ("sint".equals(field.type)) {
                long n = ((Number) field.value).longValue();
                write(out, varint((long) field.tag << 3));
                write(out, varint(n < 0 ? -n * 2 - 1 : n * 2));
            } else if ("float".equals(field.type)) {
                write(out, varint(((long) field.tag << 3) | 5));
                write(out, le32i(Float.floatToIntBits(((Number) field.value).floatValue())));
            } else {
                byte[] bytes = field.value instanceof byte[]
                        ? (byte[]) field.value
                        : field.value.toString().getBytes(StandardCharsets.UTF_8);
                if (bytes.length > 0) {
                    write(out, varint(((long) field.tag << 3) | 2));
                    write(out, varint(bytes.length));
                    write(out, bytes);
                }
            }
        }
        return out.toByteArray();
    }

    static void write(ByteArrayOutputStream out, byte[] b) {
        out.write(b, 0, b.length);
    }

    private static int getIv(int initial, byte[] data) {
        int value = initial;
        for (int i = 0; i < data.length; i++) {
            value = (i & 1) == 0
                    ? (value >>> 4) ^ value ^ (value << 6) ^ u(data[i])
                    : ~(((value >>> 7) ^ value ^ (u(data[i]) | (value << 12))));
        }
        return value;
    }

    private static int iv(byte[] query, byte[] body, int ts) {
        return getIv(getIv(getIv(0x20230928, query), body), le32i(ts));
    }

    /** mobileV5 路径要求 branch == 12；通过微调 _rticket 命中。 */
    public int branch(String query, byte[] bodyMd5, int ts) {
        return (iv(sm3(query.getBytes(StandardCharsets.UTF_8)), bodyMd5, ts) & 15) == 12 ? 0 : 1;
    }

    private static int sumMd5(byte[] data) {
        int check = 0x20220420;
        for (int i = 0; i < 12; i++) {
            int temp = (check >>> ((i & 1) == 0 ? 3 : 5)) ^ check;
            check = (i & 1) == 0
                    ? u(data[i]) ^ (check << 7)
                    : ~((u(data[i]) | (check << 11)));
            check ^= temp;
        }
        return (check | 4) ^ 0x1000000;
    }

    static byte[] hashF13(byte[] query, byte[] body, int ts) {
        int v = iv(query, body, ts) & 15;
        if (v != 12 && System.getProperty("forcef13") == null) {
            throw new IllegalStateException("Unsupported mobileV5 hash branch: " + v);
        }
        int ivV1 = 0x9d4a97c2;
        int count = ivV1 + ts;
        int[] tt = new int[64];
        for (int i = 0; i < HASH_TABLE.length; i++) {
            tt[i] = Integer.rotateRight(HASH_TABLE[i], (count + 1) & 255);
        }
        int shift = (count + 2) & 7;
        byte[] pad = new byte[]{
                (byte) ((0xfa | (0xfa << 8)) >>> shift),
                (byte) ((0x45 | (0x45 << 8)) >>> shift),
                (byte) ((0x61 | (0x61 << 8)) >>> shift),
                (byte) ((0xd7 | (0xd7 << 8)) >>> shift)
        };
        byte[] data = concat(query, body, le32i(ts), pad, hex("00000000000001a0"));
        int words = data.length / 4;
        int[] base = new int[words + 112];
        for (int i = 0; i < words; i++) {
            base[i] = i32(data, i * 4, false);
        }
        for (int i = 0; i < 112; i++) {
            int x = base[i + 1];
            int y = base[i + 14];
            base[words + i] = base[i] + base[i + 9]
                    + (Integer.rotateLeft(x, 14) ^ Integer.rotateLeft(x, 25) ^ (x >>> 3))
                    + (Integer.rotateLeft(y, 13) ^ Integer.rotateLeft(y, 15) ^ (y >>> 10));
        }
        int[] initial = {
                Integer.rotateRight(0x7aba4fc8, count),
                Integer.rotateRight(0x67166507, count),
                Integer.rotateRight(0x6403fa00, count),
                Integer.rotateRight(0x340f512f, count),
                Integer.rotateRight(984304912, count),
                Integer.rotateRight((int) 3005047866L, count),
                Integer.rotateRight((int) 2874125293L, count),
                Integer.rotateRight((int) 2152413264L, count)
        };
        int[] chosen = {96, 1, 3, 4, 0, 6, 5, 2, 0, 7, 7};
        int[] d = initial.clone();
        for (int i = 0; i < chosen[0]; i++) {
            int at = ivV1 + i;
            int n1 = ((d[chosen[3]] ^ d[chosen[4]]) & d[chosen[1]]) ^ d[chosen[3]];
            int n2 = Integer.rotateLeft(d[chosen[1]], 26)
                    ^ Integer.rotateLeft(d[chosen[1]], 21)
                    ^ Integer.rotateLeft(d[chosen[1]], 7);
            int n4 = base[at & 127] + n1 + n2 + tt[at & 63] + d[chosen[5]];
            int n5 = Integer.rotateLeft(d[chosen[2]], 30)
                    ^ Integer.rotateLeft(d[chosen[2]], 19)
                    ^ Integer.rotateLeft(d[chosen[2]], 10);
            int n6 = (d[chosen[2]] & d[chosen[6]])
                    | ((d[chosen[2]] | d[chosen[6]]) & d[chosen[7]]);
            int old = d[chosen[9]];
            System.arraycopy(d, 0, d, 1, 7);
            d[chosen[10]] = n5 + n6 + n4;
            d[chosen[8]] = old + n4;
        }
        byte[] ret = new byte[32];
        for (int i = 0; i < 8; i++) {
            System.arraycopy(be32i(d[i] + initial[i]), 0, ret, i * 4, 4);
        }
        byte[] folded = new byte[16];
        for (int i = 0; i < 16; i++) {
            folded[i] = (byte) (u(ret[i]) ^ u(ret[i + 16]));
        }
        return concat(folded, le32i(sumMd5(folded) | 0x20));
    }

    static byte[] xmxor(byte[] data, byte[] key) {
        int[] encoded = new int[data.length];
        for (int i = 0; i < data.length; i++) {
            int at = (i * 4) & 28;
            int d0 = u(key[at]);
            int d1 = u(key[at + 1]);
            int v = u(data[i]);
            int d2 = ((((v << 4) | (v >>> 4)) & 255) + d0) & 255;
            d2 = (~d2) ^ d1;
            d2 = (((d2 & 255) << 3) | ((d2 & 255) >>> 5)) & 255;
            d2 = ((d2 + d1) & 255) ^ d0;
            encoded[data.length - i - 1] = (~d2) & 255;
        }
        int last = encoded[encoded.length - 1] ^ encoded[encoded.length - 2];
        int first = encoded[0];
        encoded[0] = ((~last) + first) & 255;
        encoded[1] = ((encoded[0] ^ encoded[encoded.length - 1] ^ 254) + encoded[1]) & 255;
        int e1 = encoded[1];
        encoded[2] = (encoded[2] + ((last - first) ^ (((e1 << 3) | (e1 >>> 5)) & 255) ^ 2)) & 255;
        for (int i = 0; i < encoded.length - 4; i++) {
            int temp = (((encoded[i + 2] << 3) | (encoded[i + 2] >>> 5)) & 255)
                    ^ encoded[i + 1] ^ (i + 3);
            encoded[i + 3] = ((~temp) + encoded[i + 3]) & 255;
        }
        encoded[encoded.length - 1] = encoded[encoded.length - 1] ^ encoded[encoded.length - 2];
        int sum = 0;
        for (int i = 1; i < encoded.length; i++) {
            sum += encoded[i];
        }
        encoded[0] = ((encoded[0] ^ encoded[1]) + sum) & 255;
        byte[] out = new byte[encoded.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) encoded[i];
        }
        return out;
    }

    /** xmxor() 的精确逆变换，与 tools/decrypt_medusa_v5.py 对拍一致。 */
    static byte[] unXmxor(byte[] encoded, byte[] key) {
        int n = encoded.length;
        int[] e = new int[n];
        for (int i = 0; i < n; i++) {
            e[i] = u(encoded[i]);
        }
        int sum = 0;
        for (int i = 1; i < n; i++) {
            sum += e[i];
        }
        int pre7_0 = ((e[0] - sum) & 255) ^ e[1];
        e[n - 1] ^= e[n - 2];
        int pre7_last = e[n - 1];
        for (int i = n - 5; i >= 0; i--) {
            int temp = ((((e[i + 2] << 3) | (e[i + 2] >>> 5)) & 255) ^ e[i + 1] ^ (i + 3)) & 255;
            e[i + 3] = (e[i + 3] - ((~temp) & 255)) & 255;
        }
        int last = pre7_last ^ e[n - 2];
        int orig0 = (pre7_0 - ((~last) & 255)) & 255;
        e[2] = (e[2] - (((last - orig0) ^ (((e[1] << 3) | (e[1] >>> 5)) & 255) ^ 2) & 255)) & 255;
        e[1] = (e[1] - ((pre7_0 ^ pre7_last ^ 254) & 255)) & 255;
        e[0] = orig0;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int at = (i * 4) & 28;
            int d0 = u(key[at]);
            int d1 = u(key[at + 1]);
            int step5 = e[n - 1 - i] ^ 255;
            int step4 = step5 ^ d0;
            int step3 = (step4 - d1) & 255;
            int step2 = ((step3 >>> 3) | (step3 << 5)) & 255;
            int step1 = ((~step2) ^ d1) & 255;
            int v = (step1 - d0) & 255;
            out[i] = (byte) ((v >>> 4) | ((v << 4) & 255));
        }
        return out;
    }

    static final class AesV3V5 {
        private final int[] box = new int[256];
        private final int[] con;
        private final int[] order;
        int[][] keys = new int[12][4];

        AesV3V5(byte[] key, int timestamp) {
            int word = timestamp & 3;
            for (int i = 0; i < 256; i++) {
                box[i] = u(SBOX[word * 256 + i]);
            }
            con = new int[][]{
                    {2, 0, 3, 1}, {1, 3, 2, 0}, {3, 2, 1, 0}, {2, 3, 1, 0}
            }[word];
            order = new int[][]{
                    {0, 9, 14, 15, 4, 13, 2, 7, 8, 1, 6, 3, 12, 5, 10, 11},
                    {0, 9, 14, 11, 4, 13, 2, 3, 8, 1, 6, 15, 12, 5, 10, 7},
                    {0, 9, 14, 3, 4, 13, 2, 15, 8, 1, 6, 11, 12, 5, 10, 7},
                    {0, 9, 14, 15, 4, 13, 2, 3, 8, 1, 6, 11, 12, 5, 10, 7}
            }[word];
            int initial = new int[]{0xbbb5de72, 0xd4638d5b, 0x92a5f73b, 0x89f8a1c9}[word];
            byte[] initBytes = le32i(initial);
            byte[] expandedBytes = new byte[48];
            for (int i = 0; i < 16; i++) {
                expandedBytes[i] = (byte) (initBytes[i & 3] ^ key[i]);
            }
            int[] expanded = new int[48];
            for (int i = 0; i < 48; i++) {
                expanded[i] = u(expandedBytes[i]);
            }
            int rounds = 8;
            for (int i = 4; i < 12; i++) {
                int at = 4 * (i - 1);
                int a = expanded[at], b = expanded[at + 1], c = expanded[at + 2], d = expanded[at + 3];
                if ((i & 3) == 0) {
                    int t = ((initial >>> (rounds & 24)) ^ box[b]) & 255;
                    b = box[c];
                    c = box[d];
                    d = box[a];
                    a = t;
                }
                rounds += 2;
                expanded[at + 4] = a ^ expanded[at - 12];
                expanded[at + 5] = b ^ expanded[at - 11];
                expanded[at + 6] = c ^ expanded[at - 10];
                expanded[at + 7] = d ^ expanded[at - 9];
            }
            for (int i = 0; i < 12; i++) {
                System.arraycopy(expanded, i * 4, keys[i], 0, 4);
            }
        }

        byte[] block(byte[] value) {
            int[][] rows = new int[4][4];
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    rows[i][j] = u(value[i * 4 + j]);
                }
            }
            addCon(rows, 0);
            for (int round = 1; round <= 2; round++) {
                for (int i = 0; i < 4; i++) {
                    for (int j = 0; j < 4; j++) {
                        rows[i][j] = box[rows[i][j]];
                    }
                }
                int[][] before = new int[4][4];
                for (int i = 0; i < 4; i++) {
                    before[i] = rows[i].clone();
                }
                for (int i = 0; i < 4; i++) {
                    rows[i] = before[con[i]].clone();
                }
                int[] flat = new int[16];
                for (int i = 0; i < 4; i++) {
                    System.arraycopy(rows[i], 0, flat, i * 4, 4);
                }
                for (int i = 0; i < 16; i++) {
                    rows[i / 4][i % 4] = flat[order[i]];
                }
                if (round == 1) {
                    for (int i = 0; i < 4; i++) {
                        int[] old = rows[i].clone();
                        for (int j = 0; j < 4; j++) {
                            rows[i][j] = old[con[j]];
                        }
                    }
                    for (int i = 0; i < 4; i++) {
                        int t = rows[0][i] ^ rows[1][i] ^ rows[2][i] ^ rows[3][i];
                        int u0 = rows[0][i];
                        rows[0][i] ^= t ^ xt(rows[0][i] ^ rows[1][i]);
                        rows[1][i] ^= t ^ xt(rows[1][i] ^ rows[2][i]);
                        rows[2][i] ^= t ^ xt(rows[2][i] ^ rows[3][i]);
                        rows[3][i] ^= t ^ xt(rows[3][i] ^ u0);
                    }
                }
                addCon(rows, round * 4);
            }
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    rows[i][j] ^= keys[4 + i][j];
                }
            }
            byte[] out = new byte[16];
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    out[i * 4 + j] = (byte) rows[i][j];
                }
            }
            return out;
        }

        private void addCon(int[][] rows, int offset) {
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    rows[i][j] ^= keys[offset + i][con[j]];
                }
            }
        }

        byte[] blockInv(byte[] value) {
            int[] invBox = new int[256];
            for (int i = 0; i < 256; i++) {
                invBox[box[i]] = i;
            }
            int[][] rows = new int[4][4];
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    rows[i][j] = u(value[i * 4 + j]);
                }
            }
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    rows[i][j] ^= keys[4 + i][j];
                }
            }
            for (int round = 2; round >= 1; round--) {
                for (int i = 0; i < 4; i++) {
                    for (int j = 0; j < 4; j++) {
                        rows[i][j] ^= keys[round * 4 + i][con[j]];
                    }
                }
                if (round == 1) {
                    for (int i = 0; i < 4; i++) {
                        int a = rows[0][i], b = rows[1][i], c = rows[2][i], d = rows[3][i];
                        rows[0][i] = gmul(a, 14) ^ gmul(b, 11) ^ gmul(c, 13) ^ gmul(d, 9);
                        rows[1][i] = gmul(a, 9) ^ gmul(b, 14) ^ gmul(c, 11) ^ gmul(d, 13);
                        rows[2][i] = gmul(a, 13) ^ gmul(b, 9) ^ gmul(c, 14) ^ gmul(d, 11);
                        rows[3][i] = gmul(a, 11) ^ gmul(b, 13) ^ gmul(c, 9) ^ gmul(d, 14);
                    }
                    for (int i = 0; i < 4; i++) {
                        int[] old = rows[i].clone();
                        for (int j = 0; j < 4; j++) {
                            rows[i][con[j]] = old[j];
                        }
                    }
                }
                int[] flat = new int[16];
                for (int i = 0; i < 4; i++) {
                    System.arraycopy(rows[i], 0, flat, i * 4, 4);
                }
                int[] src = new int[16];
                for (int i = 0; i < 16; i++) {
                    src[order[i]] = flat[i];
                }
                int[][] before = new int[4][4];
                for (int i = 0; i < 4; i++) {
                    before[con[i]] = Arrays.copyOfRange(src, i * 4, i * 4 + 4);
                }
                for (int i = 0; i < 4; i++) {
                    rows[i] = before[i].clone();
                }
                for (int i = 0; i < 4; i++) {
                    for (int j = 0; j < 4; j++) {
                        rows[i][j] = invBox[rows[i][j]];
                    }
                }
            }
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    rows[i][j] ^= keys[i][con[j]];
                }
            }
            byte[] out = new byte[16];
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    out[i * 4 + j] = (byte) rows[i][j];
                }
            }
            return out;
        }

        private static int gmul(int a, int b) {
            int res = 0;
            for (int i = 0; i < 8; i++) {
                if ((b & 1) != 0) {
                    res ^= a;
                }
                a = xt(a);
                b >>>= 1;
            }
            return res & 255;
        }

        private static int xt(int x) {
            return ((x << 1) ^ ((x & 128) != 0 ? 0x1b : 0)) & 255;
        }

        byte[] encrypt(byte[] source, byte[] iv) {
            if (source.length < 248) {
                throw new IllegalArgumentException("AesV3 requires >= 248 bytes, got " + source.length);
            }
            int[] wire = {6, 5, 3, 4, 2, 7, 1, 0};
            int[] compact = {1, 7, 3, 6, 2, 0, 4, 5};
            byte[] plaintext = new byte[32];
            for (int i = 0; i < 31; i++) {
                for (int j = 0; j < 8; j++) {
                    plaintext[i] |= (byte) (((u(source[i * 8 + j]) >>> wire[j]) & 1) << compact[j]);
                }
            }
            plaintext[31] = 1;
            byte[] first = block(xor(plaintext, 0, 16, iv));
            byte[] key = concat(first, block(xor(plaintext, 16, 16, first)));
            byte[] out = source.clone();
            for (int i = 0; i < 31; i++) {
                for (int j = 0; j < 8; j++) {
                    int at = i * 8 + j;
                    out[at] = (byte) ((u(out[at]) & ~(1 << wire[j]))
                            | ((((u(key[i]) >>> compact[j]) & 1) << wire[j])));
                }
            }
            return concat(new byte[]{key[31]}, out);
        }

        byte[] decrypt(byte[] source, byte[] iv) {
            int[] wire = {6, 5, 3, 4, 2, 7, 1, 0};
            int[] compact = {1, 7, 3, 6, 2, 0, 4, 5};
            byte[] key = new byte[32];
            key[31] = source[0];
            int[] out = new int[source.length - 1];
            for (int i = 0; i < out.length; i++) {
                out[i] = u(source[i + 1]);
            }
            for (int i = 0; i < 31; i++) {
                for (int j = 0; j < 8; j++) {
                    key[i] |= (((out[i * 8 + j] >>> wire[j]) & 1) << compact[j]);
                }
            }
            byte[] keyFirst = Arrays.copyOf(key, 16);
            byte[] keySecond = Arrays.copyOfRange(key, 16, 32);
            byte[] first = blockInv(keyFirst);
            byte[] second = blockInv(keySecond);
            int[] plaintext = new int[32];
            for (int i = 0; i < 16; i++) {
                plaintext[i] = u(first[i]) ^ u(iv[i]);
                plaintext[16 + i] = u(second[i]) ^ u(key[i]);
            }
            byte[] result = new byte[out.length];
            for (int i = 0; i < 31; i++) {
                for (int j = 0; j < 8; j++) {
                    int at = i * 8 + j;
                    result[at] = (byte) ((out[at] & ~(1 << wire[j]))
                            | ((((plaintext[i] >>> compact[j]) & 1) << wire[j])));
                }
            }
            for (int i = 248; i < result.length; i++) {
                result[i] = (byte) out[i];
            }
            return result;
        }

        private static byte[] xor(byte[] data, int offset, int len, byte[] key) {
            byte[] out = new byte[len];
            for (int i = 0; i < len; i++) {
                out[i] = (byte) (u(data[offset + i]) ^ u(key[i]));
            }
            return out;
        }
    }

    /** 生成完整 38 字段设备信封的 X-Medusa（base64）。 */
    public String medusaV5(String url, byte[] bodyMd5, int ts) {
        byte[] query = sm3(url.substring(url.indexOf('?') + 1).getBytes(StandardCharsets.UTF_8));
        byte[] f13 = hashF13(query, bodyMd5, ts);
        byte[] flags = new byte[8];
        String version = require("version_name");
        String brand = identity.getOrDefault("device_brand", "");
        if (brand.isEmpty()) {
            brand = "HONOR";
        }
        String type = require("device_type");
        int envLaunch = (int) (random.get() * 21) + 100;
        int envPid = (int) (random.get() * 2000) + 10001;
        byte[] deviceInfo = proto(
                f(1, 1, "sint"), f(2, 2, "sint"), f(3, "8662"), f(4, require("device_id")),
                f(5, deviceToken), f(6, "!noperm!"),
                f(7, -888888, "sint"), f(8, -888888, "sint"), f(9, 3, "sint"), f(10, -888888, "sint"),
                f(11, "!notset!"), f(12, "Asia/Shanghai,8"), f(13, "zh_CN"), f(14, 4, "sint"),
                f(16, 0f, "float"), f(17, 0f, "float"), f(18, 0f, "float"),
                f(19, 0f, "float"), f(20, 0f, "float"), f(21, 0f, "float"),
                f(22, require("os_version")), f(23, 41, "sint"), f(24, 36, "sint"),
                f(25, processStarted, "sint"), f(26, processStarted, "sint"),
                f(27, processStarted, "sint"), f(28, clock.getAsLong(), "sint"),
                f(29, -1, "sint"), f(30, type), f(31, brand), f(32, type), f(33, type),
                f(34, brand), f(35, brand), f(36, brand), f(38, 31, "sint")
        );
        byte[] env = proto(
                f(1, envLaunch, "sint"), f(2, 247235599, "sint"), f(3, 247235596, "sint"),
                f(5, 7, "sint"), f(6, "v04.10.03.04-bugfix"), f(7, envPid, "sint"),
                f(8, require("channel")), f(12, deviceInfo),
                f(13, proto(f(1, ts, "sint"), f(2, -2, "sint"), f(4, 200, "sint"))),
                f(14, version)
        );
        byte[] message = proto(
                f(1, MAGIC), f(2, 5, "sint"), f(3, Integer.toUnsignedLong(rand()), "sint"),
                f(4, "8662"), f(5, require("device_id")), f(6, LICENSE),
                f(7, version), f(8, "v04.10.03-ml-android"), f(9, 0x040a0300, "sint"),
                f(10, flags), f(12, ts, "sint"), f(13, f13), f(14, Arrays.copyOf(query, 6)),
                f(15, proto(f(1, 305, "sint"), f(2, 4, "sint"), f(3, 694367, "sint"),
                        f(5, 1621072674, "sint"))),
                f(16, deviceToken), f(17, ts, "sint"), f(20, "none"), f(21, FIELD21, "sint"),
                f(23, env),
                f(24, "{\"cmr\":16777216,\"cmr2\":16777216,\"un_h\":11,\"vpn\":0,\"kd\":0,\"dyn\":\"\",\"do\":1,\"tk\":true}")
        );
        int nonce = rand();
        byte[] hash = sm3(concat(SIGN_KEY, le32i(nonce), SIGN_KEY));
        int high = (nonce >>> 16) & 255;
        byte[] seed = le32i(~((((high << 11) | (nonce >>> 24)) ^ (high >>> 5) ^ high)));
        byte[] transformed = concat(flags, xmxor(message, hash));
        reverse(transformed);
        for (int i = 0; i < transformed.length; i++) {
            transformed[i] = (byte) (u(transformed[i]) ^ u(seed[(~i) & 3]));
        }
        int check = 0x18000001 | ((u(query[0]) & 63) << 14) | ((u(f13[0]) & 63) << 8);
        byte[] packed = concat(
                new byte[]{(byte) 0xca}, le32i(rand()), le32i(check), transformed,
                new byte[]{(byte) (nonce >>> 16), (byte) (nonce >>> 24)});
        byte[] encrypted = new AesV3V5(digest("MD5", Arrays.copyOfRange(SIGN_KEY, 0, 16)), ts)
                .encrypt(packed, digest("MD5", Arrays.copyOfRange(SIGN_KEY, 16, 32)));
        byte[] tsBytes = le32i(ts);
        byte[] prefix = concat(le32i(5), MAGIC);
        for (int i = 0; i < prefix.length; i++) {
            prefix[i] = (byte) (u(prefix[i]) ^ u(tsBytes[i & 3]));
        }
        if (System.getProperty("medusadbg") != null) {
            System.out.println("[MEDUSA_DBG] ts=" + ts + " nonce=" + nonce
                    + " message=" + hexLower(message)
                    + " transformed=" + hexLower(transformed)
                    + " packed=" + hexLower(packed)
                    + " encrypted=" + hexLower(encrypted));
        }
        return Base64.getEncoder().encodeToString(concat(
                prefix,
                new byte[]{(byte) nonce, (byte) (nonce >>> 8), 0, 1},
                encrypted));
    }

    static String hexLower(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(String.format("%02x", u(x)));
        }
        return sb.toString();
    }

    public String helios(int ts) {
        int r = rand();
        byte[] ascii = digest("MD5", concat(le32i(r), "8662".getBytes(StandardCharsets.UTF_8)));
        StringBuilder hex = new StringBuilder(32);
        for (byte b : ascii) {
            hex.append(String.format("%02x", u(b)));
        }
        List<Long> words = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            words.add(i64(hex.toString().getBytes(StandardCharsets.US_ASCII), i * 8, true));
        }
        List<Long> table = new ArrayList<>();
        table.add(words.get(0));
        long b0 = words.remove(0);
        long b8 = words.remove(0);
        for (int i = 0; i < 34; i++) {
            long x8 = (Long.rotateRight(b8, 8) + b0) ^ i;
            words.add(x8);
            x8 ^= Long.rotateRight(b0, 61);
            table.add(x8);
            b0 = x8;
            b8 = words.remove(0);
        }
        byte[] text = (ts + "-" + LICENSE + "-8662").getBytes(StandardCharsets.UTF_8);
        int padding = 16 - text.length % 16;
        byte[] data = concat(text, new byte[padding]);
        for (int i = 0; i < padding; i++) {
            data[text.length + i] = (byte) padding;
        }
        byte[] output = le32i(r);
        for (int at = 0; at < data.length; at += 16) {
            long a = i64(data, at, true);
            long b = i64(data, at + 8, true);
            for (int i = 0; i < 34; i++) {
                b = table.get(i) ^ (a + Long.rotateRight(b, 8));
                a = b ^ Long.rotateRight(a, 61);
            }
            output = concat(output, le64(a), le64(b));
        }
        return Base64.getEncoder().encodeToString(output);
    }

    /** 生成仅含 Khronos/Helios/Medusa 的 v04.10.03 播放头，并自动微调 _rticket 命中 branch 12。 */
    public Request signPlayback(String base, Map<String, String> values, byte[] body) {
        int ts = (int) (clock.getAsLong() / 1000);
        byte[] bodyMd5 = body == null ? new byte[16] : digest("MD5", body);
        for (int offset = 0; offset < 1024; offset++) {
            long ticket = clock.getAsLong() + offset;
            Map<String, String> q = new LinkedHashMap<>(values);
            q.put("_rticket", String.valueOf(ticket));
            String query = encode(q);
            if (branch(query, bodyMd5, ts) != 0) {
                continue;
            }
            String url = base + "?" + query;
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("x-khronos", String.valueOf(ts));
            headers.put("x-helios", helios(ts));
            headers.put("x-medusa", medusaV5(url, bodyMd5, ts));
            if (body != null) {
                headers.put("Content-Type", "application/json; charset=utf-8");
                headers.put("x-ss-stub", hexUpper(digest("MD5", body)));
            }
            return new Request(url, headers);
        }
        throw new IllegalStateException("无法生成 v5 播放签名（branch 12 未命中）");
    }

    private String require(String key) {
        String v = identity.get(key);
        if (v == null || v.isEmpty()) {
            throw new IllegalArgumentException("identity 缺少 " + key);
        }
        return v;
    }

    public static String encode(Map<String, String> values) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        }
        return sb.toString();
    }

    public static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20").replace("%7E", "~");
    }

    static byte[] digest(String alg, byte[] data) {
        try {
            return MessageDigest.getInstance(alg).digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static byte[] sm3(byte[] data) {
        return Sm3.digest(data);
    }

    static byte[] hex(String s) {
        int len = s.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String hexUpper(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(String.format("%02X", u(x)));
        }
        return sb.toString();
    }

    static byte[] le32i(int n) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array();
    }

    private static byte[] be32i(int n) {
        return ByteBuffer.allocate(4).putInt(n).array();
    }

    private static byte[] le64(long n) {
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(n).array();
    }

    private static int le32iVal(int n) {
        return n;
    }

    static int i32(byte[] data, int at, boolean little) {
        return ByteBuffer.wrap(data, at, 4)
                .order(little ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN)
                .getInt();
    }

    private static long i64(byte[] data, int at, boolean little) {
        return ByteBuffer.wrap(data, at, 8)
                .order(little ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN)
                .getLong();
    }

    static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] p : parts) {
            total += p.length;
        }
        byte[] out = new byte[total];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    static void reverse(byte[] b) {
        for (int i = 0, j = b.length - 1; i < j; i++, j--) {
            byte t = b[i];
            b[i] = b[j];
            b[j] = t;
        }
    }

    /** GM/T 0004-2012 SM3（零额外依赖；对 "abc" 等于 66c7f0f4...）。 */
    private static final class Sm3 {
        private static final int[] IV = {
                0x7380166f, 0x4914b2b9, 0x172442d7, 0xda8a0600,
                0xa96f30bc, 0x163138aa, 0xe38dee4d, 0xb0fb0e4e
        };

        static byte[] digest(byte[] msg) {
            long bitLen = (long) msg.length * 8;
            int padLen = (56 - (msg.length + 1) % 64 + 64) % 64;
            byte[] padded = new byte[msg.length + 1 + padLen + 8];
            System.arraycopy(msg, 0, padded, 0, msg.length);
            padded[msg.length] = (byte) 0x80;
            for (int i = 0; i < 8; i++) {
                padded[padded.length - 1 - i] = (byte) (bitLen >>> (8 * i));
            }
            int[] v = IV.clone();
            for (int off = 0; off < padded.length; off += 64) {
                int[] w = new int[68];
                for (int i = 0; i < 16; i++) {
                    w[i] = i32(padded, off + i * 4, false);
                }
                for (int i = 16; i < 68; i++) {
                    w[i] = p1(w[i - 16] ^ w[i - 9] ^ Integer.rotateLeft(w[i - 3], 15))
                            ^ Integer.rotateLeft(w[i - 13], 7) ^ w[i - 6];
                }
                int[] w1 = new int[64];
                for (int i = 0; i < 64; i++) {
                    w1[i] = w[i] ^ w[i + 4];
                }
                int a = v[0], b = v[1], c = v[2], d = v[3];
                int e = v[4], f = v[5], g = v[6], h = v[7];
                for (int j = 0; j < 64; j++) {
                    int t = j < 16 ? 0x79cc4519 : 0x7a879d8a;
                    int ss1 = Integer.rotateLeft(Integer.rotateLeft(a, 12) + e + Integer.rotateLeft(t, j), 7);
                    int ss2 = ss1 ^ Integer.rotateLeft(a, 12);
                    int tt1 = (j < 16 ? (a ^ b ^ c) : ((a & b) | (a & c) | (b & c))) + d + ss2 + w1[j];
                    int tt2 = (j < 16 ? (e ^ f ^ g) : ((e & f) | (~e & g))) + h + ss1 + w[j];
                    d = c;
                    c = Integer.rotateLeft(b, 9);
                    b = a;
                    a = tt1;
                    h = g;
                    g = Integer.rotateLeft(f, 19);
                    f = e;
                    e = p0(tt2);
                }
                v[0] ^= a; v[1] ^= b; v[2] ^= c; v[3] ^= d;
                v[4] ^= e; v[5] ^= f; v[6] ^= g; v[7] ^= h;
            }
            byte[] out = new byte[32];
            for (int i = 0; i < 8; i++) {
                System.arraycopy(be32i(v[i]), 0, out, i * 4, 4);
            }
            return out;
        }

        private static int p0(int x) {
            return x ^ Integer.rotateLeft(x, 9) ^ Integer.rotateLeft(x, 17);
        }

        private static int p1(int x) {
            return x ^ Integer.rotateLeft(x, 15) ^ Integer.rotateLeft(x, 23);
        }
    }
}
