"""离线解密 V5 X-Medusa 明文（纯协议分析工具，不参与生产签名）。

算法来源：research/medusa-v5-ref/{Signer.kt,AesV3.kt,V5Constants.kt}。
先用公开合成夹具 signing-v5-playback-envelope.json 自证 roundtrip，再解密
真机 oracle 与 guest 样本，定位 104B 长度缺口对应的明文字段。
"""
import base64
import hashlib
import json
import re
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONST = (ROOT / "research/medusa-v5-ref/V5Constants.kt").read_text(encoding="utf-8")
MAGIC = bytes.fromhex(re.search(r'val magic = hex\("([0-9a-f]+)"\)', CONST).group(1))
SIGN_KEY = bytes.fromhex(re.search(r'val signKey = hex\("([0-9a-f]+)"\)', CONST).group(1))
SBOX_HEX = "".join(re.findall(r'"([0-9a-f]{128,})"', CONST))
SBOX = bytes.fromhex(SBOX_HEX)
assert len(SBOX) == 1024, len(SBOX)

U = lambda x: x & 255
ROTL = lambda x, n: (((x << n) | (x >> (32 - n))) & 0xffffffff)
LE32 = lambda n: struct.pack("<I", n & 0xffffffff)

WIRE = (6, 5, 3, 4, 2, 7, 1, 0)
COMPACT = (1, 7, 3, 6, 2, 0, 4, 5)
INITIAL = (0xbbb5de72, 0xd4638d5b, 0x92a5f73b, 0x89f8a1c9)
CON = (
    (2, 0, 3, 1),
    (1, 3, 2, 0),
    (3, 2, 1, 0),
    (2, 3, 1, 0),
)
ORDER = (
    (0, 9, 14, 15, 4, 13, 2, 7, 8, 1, 6, 3, 12, 5, 10, 11),
    (0, 9, 14, 11, 4, 13, 2, 3, 8, 1, 6, 15, 12, 5, 10, 7),
    (0, 9, 14, 3, 4, 13, 2, 15, 8, 1, 6, 11, 12, 5, 10, 7),
    (0, 9, 14, 15, 4, 13, 2, 3, 8, 1, 6, 11, 12, 5, 10, 7),
)


class AesV3V5:
    def __init__(self, key: bytes, ts: int):
        w = ts & 3
        self.box = [U(b) for b in SBOX[w * 256:(w + 1) * 256]]
        self.con = CON[w]
        self.order = ORDER[w]
        initial = INITIAL[w]
        expanded = bytearray(
            bytes(LE32(initial)) * 4
        )
        for i in range(16):
            expanded[i] ^= key[i]
        expanded += bytes(32)
        rounds = 8
        for i in range(4, 12):
            at = 4 * (i - 1)
            a, b, c, d = expanded[at:at + 4]
            if i & 3 == 0:
                t = ((initial >> (rounds & 24)) ^ self.box[b]) & 255
                b, c, d, a = self.box[c], self.box[d], self.box[a], t
            rounds += 2
            expanded[at + 4] = a ^ expanded[at - 12]
            expanded[at + 5] = b ^ expanded[at - 11]
            expanded[at + 6] = c ^ expanded[at - 10]
            expanded[at + 7] = d ^ expanded[at - 9]
        self.keys = [expanded[i * 4:i * 4 + 4] for i in range(12)]

    @staticmethod
    def xt(x):
        return ((x << 1) ^ (0x1b if x & 128 else 0)) & 255

    @staticmethod
    def gmul(a, b):
        res = 0
        for _ in range(8):
            if b & 1:
                res ^= a
            a = AesV3V5.xt(a)
            b >>= 1
        return res & 255

    def block_inv(self, value: bytes) -> bytes:
        """block() 的精确逆，用于从 AesV3 ciphertext 还原 plaintext。"""
        inv_box = [0] * 256
        for i, v in enumerate(self.box):
            inv_box[v] = i
        rows = [[U(value[i * 4 + j]) for j in range(4)] for i in range(4)]

        def add_con(off):
            for i in range(4):
                for j in range(4):
                    rows[i][j] ^= self.keys[off + i][self.con[j]]

        for i in range(4):
            for j in range(4):
                rows[i][j] ^= self.keys[4 + i][j]
        for rnd in (2, 1):
            add_con(rnd * 4)
            if rnd == 1:
                for i in range(4):
                    a, b, c, d = rows[0][i], rows[1][i], rows[2][i], rows[3][i]
                    rows[0][i] = self.gmul(a, 14) ^ self.gmul(b, 11) ^ self.gmul(c, 13) ^ self.gmul(d, 9)
                    rows[1][i] = self.gmul(a, 9) ^ self.gmul(b, 14) ^ self.gmul(c, 11) ^ self.gmul(d, 13)
                    rows[2][i] = self.gmul(a, 13) ^ self.gmul(b, 9) ^ self.gmul(c, 14) ^ self.gmul(d, 11)
                    rows[3][i] = self.gmul(a, 11) ^ self.gmul(b, 13) ^ self.gmul(c, 9) ^ self.gmul(d, 14)
                for i in range(4):
                    old = rows[i][:]
                    for j in range(4):
                        rows[i][self.con[j]] = old[j]
            flat = [x for row in rows for x in row]
            src = [0] * 16
            for i in range(16):
                src[self.order[i]] = flat[i]
            for i in range(4):
                rows[i] = src[i * 4:i * 4 + 4]
            before = [[0] * 4 for _ in range(4)]
            for i in range(4):
                before[self.con[i]] = rows[i]
            rows = before
            for i in range(4):
                for j in range(4):
                    rows[i][j] = inv_box[rows[i][j]]
        add_con(0)
        return bytes(x for row in rows for x in row)

    def block(self, value: bytes) -> bytes:
        rows = [[U(value[i * 4 + j]) for j in range(4)] for i in range(4)]

        def add_con(off):
            for i in range(4):
                for j in range(4):
                    rows[i][j] ^= self.keys[off + i][self.con[j]]

        add_con(0)
        for rnd in (1, 2):
            for i in range(4):
                for j in range(4):
                    rows[i][j] = self.box[rows[i][j]]
            before = [row[:] for row in rows]
            for i in range(4):
                rows[i] = before[self.con[i]][:]
            flat = [x for row in rows for x in row]
            for i in range(16):
                rows[i // 4][i % 4] = flat[self.order[i]]
            if rnd == 1:
                for i in range(4):
                    old = rows[i][:]
                    rows[i] = [old[self.con[j]] for j in range(4)]
                for i in range(4):
                    t = rows[0][i] ^ rows[1][i] ^ rows[2][i] ^ rows[3][i]
                    u0 = rows[0][i]
                    rows[0][i] ^= t ^ self.xt(rows[0][i] ^ rows[1][i])
                    rows[1][i] ^= t ^ self.xt(rows[1][i] ^ rows[2][i])
                    rows[2][i] ^= t ^ self.xt(rows[2][i] ^ rows[3][i])
                    rows[3][i] ^= t ^ self.xt(rows[3][i] ^ u0)
            add_con(rnd * 4)
        for i in range(4):
            for j in range(4):
                rows[i][j] ^= self.keys[4 + i][j]
        return bytes(x for row in rows for x in row)

    def encrypt(self, source: bytes, iv: bytes) -> bytes:
        plaintext = bytearray(32)
        for i in range(31):
            for j in range(8):
                plaintext[i] |= (((U(source[i * 8 + j]) >> WIRE[j]) & 1) << COMPACT[j])
        plaintext[31] = 1
        first = self.block(bytes(U(a) ^ U(b) for a, b in zip(plaintext[:16], iv)))
        second = self.block(bytes(U(a) ^ U(b) for a, b in zip(plaintext[16:], first)))
        key = first + second
        out = bytearray(source)
        for i in range(31):
            for j in range(8):
                at = i * 8 + j
                out[at] = (U(out[at]) & ~(1 << WIRE[j])) | (((U(key[i]) >> COMPACT[j]) & 1) << WIRE[j])
        return bytes([key[31]]) + bytes(out)

    def decrypt(self, encrypted: bytes, iv: bytes) -> bytes:
        # encrypted = [key[31]] + out；out 的 wire 位承载 key[0..30] 的 compact 位
        key = bytearray(32)
        key[31] = U(encrypted[0])
        out = bytearray(encrypted[1:])
        for i in range(31):
            for j in range(8):
                at = i * 8 + j
                key[i] |= (((U(out[at]) >> WIRE[j]) & 1) << COMPACT[j])
        plaintext = bytes(U(a) ^ U(b) for a, b in zip(self.block_inv(bytes(key[:16])), iv))
        plaintext += bytes(U(a) ^ U(b) for a, b in zip(self.block_inv(bytes(key[16:])), key[:16]))
        source = bytearray(out)
        for i in range(31):
            for j in range(8):
                at = i * 8 + j
                source[at] = (U(source[at]) & ~(1 << WIRE[j])) | (
                    ((U(plaintext[i]) >> COMPACT[j]) & 1) << WIRE[j]
                )
        return bytes(source)


def rotr3(x):
    x &= 255
    return ((x >> 3) | (x << 5)) & 255


def rotr4(x):
    x &= 255
    return ((x >> 4) | (x << 4)) & 255


def rotl3(x):
    x &= 255
    return ((x << 3) | (x >> 5)) & 255


def xmxor(data: bytes, key: bytes) -> bytes:
    """Signer.kt / MedusaV5FullEnvelope.xmxor() 的前向实现（用于自证）。"""
    n = len(data)
    e = [0] * n
    for i in range(n):
        at = (i * 4) & 28
        d0, d1 = U(key[at]), U(key[at + 1])
        v = U(data[i])
        d2 = ((((v << 4) | (v >> 4)) & 255) + d0) & 255
        d2 = ((~d2) ^ d1) & 255
        d2 = (((d2 & 255) << 3) | ((d2 & 255) >> 5)) & 255
        d2 = ((d2 + d1) & 255) ^ d0
        e[n - 1 - i] = (~d2) & 255
    last = e[n - 1] ^ e[n - 2]
    first = e[0]
    e[0] = ((~last) + first) & 255
    e[1] = ((e[0] ^ e[n - 1] ^ 254) + e[1]) & 255
    e1 = e[1]
    e[2] = (e[2] + ((last - first) ^ (((e1 << 3) | (e1 >> 5)) & 255) ^ 2)) & 255
    for i in range(n - 4):
        temp = ((((e[i + 2] << 3) | (e[i + 2] >> 5)) & 255) ^ e[i + 1] ^ (i + 3))
        e[i + 3] = ((~temp) + e[i + 3]) & 255
    e[n - 1] ^= e[n - 2]
    e[0] = ((e[0] ^ e[1]) + sum(e[1:])) & 255
    return bytes(e)


def un_xmxor(encoded: bytes, key: bytes) -> bytes:
    """xmxor() 的精确逆变换。"""
    n = len(encoded)
    e = bytearray(encoded)
    # 逆最终步 e[0] = ((e[0] ^ e[1]) + sum(e[1:])) & 255
    e[0] = ((U(e[0]) - sum(U(x) for x in e[1:])) & 255) ^ U(e[1])
    pre7_0 = U(e[0])
    # 逆 e[n-1] ^= e[n-2]
    e[n - 1] ^= U(e[n - 2])
    pre7_last = U(e[n - 1])
    # 逆递推（i 从 n-5 递减到 0）
    for i in range(n - 5, -1, -1):
        temp = (rotl3(U(e[i + 2])) ^ U(e[i + 1]) ^ (i + 3)) & 255
        e[i + 3] = (U(e[i + 3]) - ((~temp) & 255)) & 255
    last = pre7_last ^ U(e[n - 2])
    orig0 = (pre7_0 - ((~last) & 255)) & 255  # step2 时的 first
    # 逆 e[2]
    e[2] = (U(e[2]) - (((last - orig0) ^ rotl3(U(e[1])) ^ 2) & 255)) & 255
    # 逆 e[1]（此时 e[0]=pre7_0, e[n-1]=pre7_last）
    e[1] = (U(e[1]) - ((pre7_0 ^ pre7_last ^ 254) & 255)) & 255
    # 逆 e[0]
    e[0] = orig0
    # 逆 step A + reverse
    out = bytearray(n)
    for i in range(n):
        at = (i * 4) & 28
        d0, d1 = U(key[at]), U(key[at + 1])
        step5 = U(e[n - 1 - i]) ^ 255
        step4 = step5 ^ d0
        step3 = (step4 - d1) & 255
        step2 = rotr3(step3)
        step1 = ((~step2) ^ d1) & 255
        v = rotr4((step1 - d0) & 255)
        out[i] = v
    return bytes(out)


def decrypt_medusa(medusa_b64: str, khronos: int):
    raw = base64.b64decode(medusa_b64)
    assert len(raw) >= 48, len(raw)
    ts = khronos & 0xffffffff
    ts_bytes = LE32(ts)
    prefix = bytes(U(raw[i]) ^ U(ts_bytes[i & 3]) for i in range(20))
    version = struct.unpack_from("<I", prefix, 0)[0]
    assert version in (3, 5), f"unexpected version {version}"
    hdr = raw[20:24]
    nonce = hdr[0] | (hdr[1] << 8)
    enc = raw[24:]
    key = SIGN_KEY if version == 5 else bytes.fromhex("b23c2a470a20d105dc3f8c4438f8272ed46d6c89ffdcdedd5108698d26e9489d")
    md5 = hashlib.md5
    carrier = AesV3V5(md5(key[:16]).digest(), ts)
    packed = carrier.decrypt(enc, md5(key[16:]).digest())
    assert U(packed[0]) == (0xca if version == 5 else 0x35), hex(U(packed[0]))
    nonce |= packed[-2] << 16 | packed[-1] << 24
    transformed = bytearray(packed[9:-2])
    hash_key = hashlib.new("sm3", key + LE32(nonce) + key).digest()
    high = (nonce >> 16) & 255
    seed = LE32(~(((high << 11) | (nonce >> 24)) ^ (high >> 5) ^ high))
    for i in range(len(transformed)):
        transformed[i] ^= U(seed[(~i) & 3])
    transformed.reverse()
    flags = bytes(transformed[:8])
    message = un_xmxor(bytes(transformed[8:]), hash_key)
    return {
        "version": version,
        "magic": prefix[4:20].hex(),
        "flags": flags,
        "nonce": nonce,
        "rand_word": struct.unpack_from("<I", packed, 1)[0],
        "check_word": struct.unpack_from("<I", packed, 5)[0],
        "packed_len": len(packed),
        "message_len": len(message),
        "message": message,
        "raw_len": len(raw),
    }


def parse_proto(data: bytes):
    """只解析 varint / length-delimited 字段，用于展示明文结构。"""
    fields = []
    i = 0
    n = len(data)
    while i < n:
        tag = 0
        shift = 0
        while i < n:
            b = data[i]
            i += 1
            tag |= (b & 127) << shift
            if not b & 128:
                break
            shift += 7
        num, wt = tag >> 3, tag & 7
        if num == 0:
            break
        if wt == 0:
            val = 0
            shift = 0
            while i < n:
                b = data[i]
                i += 1
                val |= (b & 127) << shift
                if not b & 128:
                    break
                shift += 7
            fields.append((num, "varint", val))
        elif wt == 2:
            ln = 0
            shift = 0
            while i < n:
                b = data[i]
                i += 1
                ln |= (b & 127) << shift
                if not b & 128:
                    break
                shift += 7
            blob = data[i:i + ln]
            i += ln
            try:
                text = blob.decode("utf-8")
                printable = all(32 <= ord(c) < 127 for c in text)
            except UnicodeDecodeError:
                printable = False
            fields.append((num, "bytes", blob if printable else None, text if printable else blob.hex()))
        elif wt == 5:
            fields.append((num, "fixed32", data[i:i + 4].hex()))
            i += 4
        elif wt == 1:
            fields.append((num, "fixed64", data[i:i + 8].hex()))
            i += 8
        else:
            fields.append((num, f"wire{wt}", "?"))
            break
    return fields


def encrypt_medusa(message: bytes, flags: bytes, ts: int, nonce: int,
                   rand_word: int = 0, check_word: int = 0x18000001, key: bytes = SIGN_KEY):
    """与 decrypt_medusa 完全互逆；用于验证对明文具备完整读写能力。"""
    assert len(flags) == 8
    ts &= 0xffffffff
    nonce &= 0xffffffff
    hash_key = hashlib.new("sm3", key + LE32(nonce) + key).digest()
    transformed = bytearray(reversed(flags + xmxor(message, hash_key)))
    high = (nonce >> 16) & 255
    seed = LE32(~(((high << 11) | (nonce >> 24)) ^ (high >> 5) ^ high))
    for i in range(len(transformed)):
        transformed[i] ^= U(seed[(~i) & 3])
    packed = bytes([0xca]) + LE32(rand_word) + LE32(check_word) + bytes(transformed) + bytes([
        (nonce >> 16) & 255, (nonce >> 24) & 255
    ])
    carrier = AesV3V5(hashlib.md5(key[:16]).digest(), ts)
    encrypted = carrier.encrypt(packed, hashlib.md5(key[16:]).digest())
    prefix = bytes(LE32(5)) + MAGIC
    ts_bytes = LE32(ts)
    prefix = bytes(U(prefix[i]) ^ U(ts_bytes[i & 3]) for i in range(20))
    return base64.b64encode(prefix + bytes([nonce & 255, (nonce >> 8) & 255, 0, 1]) + encrypted).decode()


def dump(label: str, medusa_b64: str, khronos: int):
    info = decrypt_medusa(medusa_b64, khronos)
    print(f"\n=== {label} ===")
    print("raw=%d version=%d magic=%s flags=%s msg=%d packed=%d" % (
        info["raw_len"], info["version"], info["magic"], info["flags"],
        info["message_len"], info["packed_len"]))
    for f in parse_proto(info["message"]):
        num = f[0]
        if f[1] == "bytes":
            blob, text = f[2], f[3]
            if blob is None:
                print(f"  f{num:2d} bytes({len(text)//2}) = {text[:80]}")
            else:
                val = text if len(text) <= 160 else text[:160] + "..."
                print(f"  f{num:2d} str({len(text)}) = {val!r}")
        else:
            print(f"  f{num:2d} {f[1]} = {f[2]}")
    return info


if __name__ == "__main__":
    # 1. 公开合成夹具 roundtrip 自证
    fx = json.loads((ROOT / "research/medusa-v5-ref/signing-v5-playback-envelope.json").read_text(encoding="utf-8"))
    info = dump("PUBLIC_FIXTURE", fx["headers"]["x-medusa"], int(fx["headers"]["x-khronos"]))
    assert info["magic"] == MAGIC.hex(), "fixture magic mismatch"
    assert b"7.4.5.32" in info["message"], "fixture plaintext missing version"

    if len(sys.argv) > 1:
        for path in sys.argv[1:]:
            obj = json.loads(Path(path).read_text(encoding="utf-8"))
            if "headers" in obj:
                h = obj["headers"]
                med = h.get("X-Medusa") or h.get("x-medusa")
                k = h.get("X-Khronos") or h.get("x-khronos")
                if not k and "out" in obj:
                    arr = obj["out"]
                    for j in range(0, len(arr) - 1, 2):
                        if arr[j].lower() == "x-khronos":
                            k = arr[j + 1]
                        if arr[j].lower() == "x-medusa":
                            med = arr[j + 1]
                if med and k:
                    dump(path, med, int(k))
