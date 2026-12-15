#!/usr/bin/env bash
# Запуск готового JAR и сверка состояния Liquibase в тестовой PostgreSQL.
set -euo pipefail

jar=$1
database=$2
log=$3
postgres=${CI_POSTGRES_CONTAINER:?}
database_port=${CI_POSTGRES_PORT:?}
port=${CI_BACKEND_PORT:-18080}

APP_SCHEDULING_ENABLED=false \
DISPOSABLE_EMAIL_DOMAINS_CHECKERS_DAILY_UPDATED_DOMAINS=false \
DISPOSABLE_EMAIL_DOMAINS_CHECKERS_RELOAD_ENABLED=false \
MAIL_HOST=127.0.0.1 MAIL_USERNAME=ci@example.test MAIL_PASSWORD=ci \
GOOGLE_CLIENT_ID=ci GOOGLE_CLIENT_SECRET=ci SITE_KEY_V2=ci SECRET_KEY_V2=ci \
TELEGRAM_ENABLED=false LOKI_ENABLED=false \
SPRING_PROFILES_ACTIVE= \
SERVER_ADDRESS=127.0.0.1 SERVER_PORT="$port" \
MANAGEMENT_ENDPOINT_HEALTH_GROUP_READINESS_INCLUDE=readinessState,db \
SPRING_LIQUIBASE_ENABLED=true JPA_DDL_AUTO=validate \
DB_URL="jdbc:postgresql://127.0.0.1:${database_port}/${database}" \
DB_USERNAME=epadel_user DB_PASSWORD=test LOG_PATH="$(dirname "$log")" \
java -jar "$jar" >"$log" 2>&1 &
app=$!

finish() {
  local status=$?
  trap - EXIT
  if kill -0 "$app" 2>/dev/null; then
    kill "$app" 2>/dev/null || true
  fi
  wait "$app" 2>/dev/null || true
  if (( status != 0 )); then
    tail -n 120 "$log"
  fi
  exit "$status"
}
trap finish EXIT

deadline=$(( SECONDS + 120 ))
until curl --fail --silent --max-time 2 "http://127.0.0.1:${port}/actuator/health/readiness" |
    jq -e '.status == "UP"' >/dev/null; do
  if (( SECONDS >= deadline )) || ! kill -0 "$app" 2>/dev/null; then
    echo "Приложение не достигло readiness: $database" >&2
    exit 1
  fi
  sleep 1
done

result=$(docker exec "$postgres" psql --no-psqlrc --set ON_ERROR_STOP=1 --tuples-only --no-align \
  --username epadel_user --dbname "$database" \
  --command 'SELECT count(*) > 0 AND EXISTS (SELECT FROM databasechangeloglock WHERE id = 1 AND NOT locked) FROM databasechangelog')
if [[ "$result" != t ]]; then
  echo "Liquibase не подтвердил применённый changelog: $database" >&2
  exit 1
fi
echo "Готовность приложения и применение Liquibase подтверждены: $database"
