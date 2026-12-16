#!/usr/bin/env bash
# 转发参数到 tooling/benchmark.py，支持 structured、ddd、full 三种策略。
set -euo pipefail
cd "$(dirname "$0")/.."
if [ "$#" -eq 0 ]; then
  cat >&2 <<'USAGE'
用法: ./tooling/benchmark.sh --base http://入口 --strategy structured|ddd|full --output 报告.json [--requests 1000] [--concurrency 8]
满血模型入口示例: --base http://入口/full-api --strategy full
USAGE
  exit 1
fi
exec python3 tooling/benchmark.py "$@"
