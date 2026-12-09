#!/usr/bin/env bash
# 启动独立 MySQL、后端和前端，运行 Playwright 端到端测试，结束后清理本脚本启动的进程和容器。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

CONTAINER="rbac-e2e-db-$$"
MONGO_CONTAINER="rbac-e2e-mongo-$$"
REDIS_CONTAINER="rbac-e2e-redis-$$"
DB_PORT="${E2E_DB_PORT:-13306}"
MONGO_PORT="${E2E_MONGO_PORT:-13307}"
REDIS_PORT="${E2E_REDIS_PORT:-13308}"
API_PORT="${E2E_API_PORT:-18080}"
DB_NAME="rbac_e2e"
DB_USER="rbac"
DB_PASSWORD="rbac_e2e_password"
BACKEND_PID=""
VERSION="$(cat docs/redesign/VERSION)"
JAR="backend/target/rbac-backend-${VERSION}.jar"

cleanup() {
  if [ -n "$BACKEND_PID" ] && kill -0 "$BACKEND_PID" 2>/dev/null; then
    kill "$BACKEND_PID" 2>/dev/null || true
    wait "$BACKEND_PID" 2>/dev/null || true
  fi
  docker rm -f "$CONTAINER" "$MONGO_CONTAINER" "$REDIS_CONTAINER" >/dev/null 2>&1 || true
}
trap cleanup EXIT INT TERM

command -v docker >/dev/null || {
  echo '缺少 docker，无法启动独立 MySQL。' >&2
  exit 1
}
docker info >/dev/null 2>&1 || {
  echo 'Docker 未运行。请先启动 Docker 或 OrbStack。' >&2
  exit 1
}

./tooling/generate-keys.sh >/dev/null

if [ "${E2E_SKIP_BUILD:-0}" != "1" ]; then
  if [ ! -f "$JAR" ] || [ -n "$(find backend/src -newer "$JAR" -print -quit)" ]; then
    echo "构建后端 $JAR"
    ./mvnw -q -pl backend -am package -DskipTests
  fi
fi
if [ ! -f "$JAR" ]; then
  echo "找不到 $JAR，请先构建后端或去掉 E2E_SKIP_BUILD=1。" >&2
  exit 1
fi

docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
docker run -d --name "$CONTAINER" --rm \
  -e MYSQL_ROOT_PASSWORD=rbac_e2e_root \
  -e MYSQL_DATABASE="$DB_NAME" \
  -e MYSQL_USER="$DB_USER" \
  -e MYSQL_PASSWORD="$DB_PASSWORD" \
  -p "127.0.0.1:${DB_PORT}:3306" \
  mysql:8.4 >/dev/null

echo "等待 MySQL 127.0.0.1:${DB_PORT}"
for _ in $(seq 1 90); do
  if docker exec "$CONTAINER" mysqladmin ping -h 127.0.0.1 -u"$DB_USER" -p"$DB_PASSWORD" \
    --silent >/dev/null 2>&1; then
    break
  fi
  sleep 1
done
if ! docker exec "$CONTAINER" mysqladmin ping -h 127.0.0.1 -u"$DB_USER" -p"$DB_PASSWORD" \
  --silent >/dev/null 2>&1; then
  docker logs "$CONTAINER" >&2 || true
  echo 'MySQL 未能就绪。' >&2
  exit 1
fi

docker run -d --name "$MONGO_CONTAINER" --rm \
  -p "127.0.0.1:${MONGO_PORT}:27017" \
  mongo:8.0 >/dev/null

docker run -d --name "$REDIS_CONTAINER" --rm \
  -p "127.0.0.1:${REDIS_PORT}:6379" \
  redis:7.4-alpine >/dev/null

echo "等待 Mongo 127.0.0.1:${MONGO_PORT}"
for _ in $(seq 1 60); do
  if docker exec "$MONGO_CONTAINER" mongosh --quiet --eval 'db.adminCommand({ping:1})' \
    >/dev/null 2>&1; then
    break
  fi
  sleep 1
done
if ! docker exec "$MONGO_CONTAINER" mongosh --quiet --eval 'db.adminCommand({ping:1})' \
  >/dev/null 2>&1; then
  docker logs "$MONGO_CONTAINER" >&2 || true
  echo 'Mongo 未能就绪。' >&2
  exit 1
fi

echo "等待 Redis 127.0.0.1:${REDIS_PORT}"
for _ in $(seq 1 60); do
  if docker exec "$REDIS_CONTAINER" redis-cli ping 2>/dev/null | grep -q PONG; then
    break
  fi
  sleep 1
done
if ! docker exec "$REDIS_CONTAINER" redis-cli ping 2>/dev/null | grep -q PONG; then
  docker logs "$REDIS_CONTAINER" >&2 || true
  echo 'Redis 未能就绪。' >&2
  exit 1
fi

DB_URL="jdbc:mysql://127.0.0.1:${DB_PORT}/${DB_NAME}?serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true"
echo "启动后端 127.0.0.1:${API_PORT}"
SERVER_PORT="$API_PORT" \
  DB_URL="$DB_URL" \
  DB_USER="$DB_USER" \
  DB_PASSWORD="$DB_PASSWORD" \
  JWT_PRIVATE_KEY="file:${ROOT}/.runtime/private.pem" \
  JWT_PUBLIC_KEY="file:${ROOT}/.runtime/public.pem" \
  APP_CORS_ALLOWED_ORIGINS="http://127.0.0.1:15173,http://localhost:15173" \
  BACKEND_STRATEGY="${BACKEND_STRATEGY:-structured}" \
  APP_TEST_SUPPORT=true \
  MONGODB_URI="mongodb://127.0.0.1:${MONGO_PORT}/rbac_e2e_audit" \
  SPRING_DATA_REDIS_HOST=127.0.0.1 \
  SPRING_DATA_REDIS_PORT="$REDIS_PORT" \
  SPRING_DATA_REDIS_PASSWORD= \
  AUTHZ_CACHE_TTL=60s \
  AUTHZ_CACHE_BYPASS=30s \
  AUTHZ_CACHE_PROBE=5s \
  java -jar "$JAR" >.runtime/e2e-backend.log 2>&1 &
BACKEND_PID=$!

for _ in $(seq 1 120); do
  if curl -fsS "http://127.0.0.1:${API_PORT}/actuator/health" >/dev/null 2>&1; then
    break
  fi
  if ! kill -0 "$BACKEND_PID" 2>/dev/null; then
    echo '后端启动失败。' >&2
    tail -100 .runtime/e2e-backend.log >&2 || true
    exit 1
  fi
  sleep 1
done
if ! curl -fsS "http://127.0.0.1:${API_PORT}/actuator/health" >/dev/null 2>&1; then
  echo '后端健康检查超时。' >&2
  tail -100 .runtime/e2e-backend.log >&2 || true
  exit 1
fi

E2E_API_URL="http://127.0.0.1:${API_PORT}" \
  E2E_DB_HOST=127.0.0.1 \
  E2E_DB_PORT="$DB_PORT" \
  E2E_DB_USER="$DB_USER" \
  E2E_DB_PASSWORD="$DB_PASSWORD" \
  E2E_DB_NAME="$DB_NAME" \
  npm --prefix frontend run test:e2e -- "$@"
