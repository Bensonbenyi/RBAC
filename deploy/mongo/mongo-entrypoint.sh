#!/usr/bin/env bash
# 从 Secret 读取 root 和应用密码，初始化 rbac_audit 库的最小权限账号后交给官方入口。
set -euo pipefail

rbac_password="$(cat /run/secrets/mongo_rbac_password)"

export MONGO_INITDB_ROOT_USERNAME="${MONGO_INITDB_ROOT_USERNAME:-root}"
export MONGO_INITDB_ROOT_PASSWORD_FILE=/run/secrets/mongo_root_password
export MONGO_INITDB_DATABASE="${MONGO_INITDB_DATABASE:-rbac_audit}"

cat > /docker-entrypoint-initdb.d/10-rbac-audit-user.js <<EOF
db.getSiblingDB('rbac_audit').createUser({
  user: 'rbac',
  pwd: '${rbac_password}',
  roles: [{ role: 'readWrite', db: 'rbac_audit' }]
});
EOF

exec /usr/local/bin/docker-entrypoint.sh mongod "$@"
