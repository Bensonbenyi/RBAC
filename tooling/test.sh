#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export DOCKER_HOST="${DOCKER_HOST:-$(docker context inspect --format '{{.Endpoints.docker.Host}}')}"
export TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE="${TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE:-/var/run/docker.sock}"
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
./mvnw verify | tee "$log"
if grep -q 'BlockingOperationError' "$log"; then
  echo 'BlockHound 检测到阻塞调用，详见上方日志。' >&2
  exit 1
fi
./mvnw -pl backend checkstyle:check
python3 tooling/check-architecture.py
python3 tooling/check-copy-artifact.py
npm ci --prefix frontend
npm run format:check --prefix frontend
npm test --prefix frontend
npm run build --prefix frontend
python3 tooling/write-test-summary.py
