#!/usr/bin/env bash
# 进程级看护：纯算法 v04.10.03 生产签名，异常非零退出后自动重启干净的 spring-boot:run，
# 并带 9091 端口预检（端口已被存活实例占用时不重复拉起）。
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT" || exit 1
mkdir -p "$ROOT/logs"
LOG="${SERVER_LOG:-$ROOT/logs/server_supervised.log}"
MAX_RESTARTS="${MAX_RESTARTS:-20}"
RESTART=0
while :; do
  # 端口预检：9091 已被存活实例占用时不重复拉起，避免 PortInUseException 空转耗尽重启额度
  OWNER=$(powershell -NoProfile -Command "(Get-NetTCPConnection -LocalPort 9091 -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty OwningProcess)" 2>/dev/null | tr -d '\r\n')
  if [ -n "$OWNER" ]; then
    echo "[SUPERVISE] 9091 已被 PID=$OWNER 占用，等待其退出 $(date '+%F %T')" >> "$LOG"
    sleep 5
    continue
  fi
  echo "[SUPERVISE] start #$((RESTART + 1)) $(date '+%F %T')" >> "$LOG"
  mvn -B spring-boot:run >> "$LOG" 2>&1
  RC=$?
  echo "[SUPERVISE] exit rc=$RC $(date '+%F %T')" >> "$LOG"
  if [ "$RC" -eq 0 ] || [ "$RESTART" -ge "$MAX_RESTARTS" ]; then
    break
  fi
  # 端口冲突不消耗重启额度
  if tail -60 "$LOG" | grep -q "PortInUseException"; then
    sleep 5
    continue
  fi
  RESTART=$((RESTART + 1))
  sleep 3
done
