#!/usr/bin/env bash
set -euo pipefail
export DB_PASSWORD="$(cat /run/secrets/db_password)"
if [ -f /run/secrets/mongo_rbac_password ]; then
  export SPRING_MONGODB_URI="mongodb://rbac:$(cat /run/secrets/mongo_rbac_password)@mongo:27017/rbac_audit?authSource=rbac_audit"
fi
exec java -jar /app/application.jar
