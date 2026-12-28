#!/usr/bin/env python3
"""Verify X-Helios against the GPL Signer.kt algorithm (license 646637794, aid 8662)."""
import base64
import hashlib
import json
import struct
import sys

MASK64 = (1 << 64) - 1
MASK32 = (1 << 32) - 1


def ror64(v, n):
    v &= MASK64
    return ((v >> n) | (v << (64 - n))) & MASK64


def le64(v):
    return struct.pack('<Q', v & MASK64)


def le32(v):
    return struct.pack('<I', v & MASK32)


def i64(buf, at):
    return struct.unpack_from('<q', buf, at)[0] & MASK64


def helios_from_random(ts, random32, license='646637794', aid='8662'):
    ascii_md5 = hashlib.md5(le32(random32) + aid.encode()).hexdigest().encode()
    words = [i64(ascii_md5, i * 8) for i in range(4)]
    table = [words[0]]
    b0 = words.pop(0)
    b8 = words.pop(0)
    for i in range(34):
        x8 = ((ror64(b8, 8) + b0) & MASK64) ^ i
        words.append(x8)
        x8 ^= ror64(b0, 61)
        table.append(x8)
        b0 = x8
        b8 = words.pop(0)
    text = f'{ts}-{license}-{aid}'.encode()
    pad = 16 - len(text) % 16
    data = text + bytes([pad]) * pad
    out = bytearray(le32(random32))
    for at in range(0, len(data), 16):
        a = i64(data, at)
        b = i64(data, at + 8)
        for i in range(34):
            b = table[i] ^ ((a + ror64(b, 8)) & MASK64)
            a = b ^ ror64(a, 61)
        out += le64(a) + le64(b)
    return bytes(out)


def verify(ts, b64, license='646637794', aid='8662'):
    raw = base64.b64decode(b64)
    if len(raw) != 36:
        return False, f'len={len(raw)}'
    rnd = struct.unpack_from('<I', raw, 0)[0]
    cand = helios_from_random(ts, rnd, license, aid)
    return cand == raw, f'rnd={rnd:#x} cand={base64.b64encode(cand).decode()} actual={b64}'


def main():
    for path in sys.argv[1:]:
        d = json.load(open(path, encoding='utf-8'))
        out = d.get('out') or []
        if not out and isinstance(d.get('result'), str):
            lines = [x.strip() for x in d['result'].splitlines() if x.strip()]
            out = lines
        hdrs = {out[i]: out[i + 1] for i in range(0, len(out) - 1, 2)}
        if 'X-Khronos' not in hdrs:
            print(f'{path}: no headers')
            continue
        ts = int(hdrs['X-Khronos'])
        h = hdrs['X-Helios']
        ok, info = verify(ts, h)
        print(f'{path}: ts={ts} helios_match={ok} {info}')


if __name__ == '__main__':
    main()
