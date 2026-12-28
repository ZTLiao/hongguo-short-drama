#!/usr/bin/env python3
"""纯服务端生产接口并发/稳定性压测（不伪造任何结果，全部走真实网关）。

用法:
    python tools/soak_test.py --rounds 8 --workers 6
    python tools/soak_test.py --rounds 20 --workers 8 --duration 180
"""
import argparse
import concurrent.futures
import json
import statistics
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = "http://127.0.0.1:9091"
SERIES = "7705347789412125721"

ENDPOINTS = [
    ("health", "/api/health"),
    ("login_status", "/api/login/status"),
    ("search", "/api/search?q=" + urllib.parse.quote("隐居魅帝") + "&limit=3"),
    ("rank", "/api/rank?limit=3"),
    ("recommend", "/api/recommend?limit=3"),
    ("playlist", f"/api/playlist?seriesId={SERIES}&limit=2"),
    ("tracks", f"/api/playlist/tracks?seriesId={SERIES}&limit=2"),
]


def validate(name, data):
    if name == "health":
        assert data.get("ok") is True, "health.ok != true"
        assert data.get("signBackend") == "pure-algorithm-v04.10.03", "签名后端不是纯算法"
        assert data.get("signatureValid") is True, "签名自检失败"
        sig = data.get("signature") or {}
        assert sig.get("consecutiveFailures", 0) == 0, "连续签名失败计数非零"
        return "backend=pure-v5 raw=%s" % sig.get("medusaRawBytes")
    if name == "login_status":
        assert "loggedIn" in data and "attachedPaths" in data, "登录态字段缺失"
        return "loggedIn=%s" % data["loggedIn"]
    if name == "search":
        assert data.get("count", 0) > 0, "搜索无结果"
        assert str(data.get("source", "")).startswith("pure-v5:"), "搜索未走纯算法网关"
        assert data.get("signed") is True, "搜索未签名"
        return "count=%s" % data["count"]
    if name in ("rank", "recommend", "playlist"):
        assert data.get("ok") is True and data.get("code") == 0, "%s 业务失败: %s" % (name, data.get("code"))
        assert data.get("count", 0) > 0, "%s 无结果" % name
        return "count=%s" % data["count"]
    if name == "tracks":
        assert data.get("ok") is True and data.get("code") == 0, "video_model 业务失败: %s" % data.get("code")
        assert data.get("available") is True, "video_model 降级"
        items = data.get("tracks") or data.get("items") or data.get("data") or []
        assert len(items) > 0 and data.get("count", 0) > 0, "无播放直链"
        for it in items[:2]:
            assert it.get("mainUrl"), "mainUrl 为空"
        return "count=%s mainUrl=ok" % data["count"]
    raise ValueError("未知端点 " + name)


def call(name, path, timeout=25):
    t0 = time.monotonic()
    try:
        req = urllib.request.Request(BASE + path, headers={"Accept": "application/json"})
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read()
            status = resp.status
        data = json.loads(raw.decode("utf-8"))
        detail = validate(name, data)
        return {"name": name, "ok": True, "ms": (time.monotonic() - t0) * 1000, "detail": detail, "status": status}
    except (urllib.error.HTTPError, urllib.error.URLError, ValueError, AssertionError, KeyError) as e:
        return {"name": name, "ok": False, "ms": (time.monotonic() - t0) * 1000, "err": str(e)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--rounds", type=int, default=8, help="每端点请求轮数")
    ap.add_argument("--workers", type=int, default=6, help="并发线程数")
    ap.add_argument("--duration", type=int, default=0, help="持续压测秒数（>0 时覆盖 rounds）")
    ap.add_argument("--timeout", type=int, default=25)
    args = ap.parse_args()

    deadline = time.monotonic() + args.duration if args.duration > 0 else None
    max_total = args.rounds * len(ENDPOINTS) if args.duration <= 0 else 10 ** 9
    max_inflight = args.workers * 2

    t0 = time.monotonic()
    results = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        inflight = {}
        idx = 0
        while idx < max_total and (deadline is None or time.monotonic() < deadline):
            name, path = ENDPOINTS[idx % len(ENDPOINTS)]
            inflight[pool.submit(call, name, path, args.timeout)] = None
            idx += 1
            # 有界在途请求：避免 duration 模式堆积无限队列
            while len(inflight) >= max_inflight:
                done, _ = concurrent.futures.wait(inflight, return_when=concurrent.futures.FIRST_COMPLETED)
                for fut in done:
                    results.append(fut.result())
                    del inflight[fut]
        # 排空剩余在途请求（仅已提交的有界集合）
        for fut in concurrent.futures.as_completed(inflight):
            results.append(fut.result())
    elapsed = time.monotonic() - t0

    ok = [x for x in results if x["ok"]]
    bad = [x for x in results if not x["ok"]]
    by_name = {}
    for x in results:
        by_name.setdefault(x["name"], []).append(x)
    print("[SOAK] total=%d ok=%d fail=%d workers=%d elapsed=%.1fs rps=%.2f"
          % (len(results), len(ok), len(bad), args.workers, elapsed, len(results) / max(elapsed, 0.01)))
    for name in [n for n, _ in ENDPOINTS]:
        group = by_name.get(name, [])
        if not group:
            continue
        lat = [g["ms"] for g in group if g["ok"]]
        g_ok = len(lat)
        avg = statistics.mean(lat) if lat else 0
        p95 = sorted(lat)[int(0.95 * (len(lat) - 1))] if lat else 0
        print("  %-13s ok=%d/%d avg=%.0fms p95=%.0fms" % (name, g_ok, len(group), avg, p95))
    for x in bad[:20]:
        print("  [FAIL] %s %.0fms %s" % (x["name"], x["ms"], x["err"]))
    try:
        with urllib.request.urlopen(BASE + "/api/health", timeout=10) as resp:
            h = json.load(resp)
        print("[HEALTH] signBackend=%s signatureValid=%s signCount=%s consecutiveFailures=%s login=%s"
              % (h.get("signBackend"), h.get("signatureValid"),
                 (h.get("signature") or {}).get("signCount"),
                 (h.get("signature") or {}).get("consecutiveFailures"),
                 (h.get("login") or {}).get("loggedIn")))
    except Exception as e:
        print("[HEALTH] 读取失败: %s" % e)
        return 2
    return 0 if not bad else 1


if __name__ == "__main__":
    sys.exit(main())
