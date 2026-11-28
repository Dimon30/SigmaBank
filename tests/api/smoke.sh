#!/usr/bin/env bash
# Smoke-проверка запущенного стенда. На этапе каркаса проверяет связку компонентов;
# по мере реализации дополняется сквозным сценарием «вход → заявка → решение».
set -euo pipefail

CLIENT=${CLIENT_URL:-http://localhost:3000}
BANK=${BANK_URL:-http://localhost:3001}
API=${API_URL:-http://localhost:8080}
MOCKS=${MOCKS_URL:-http://localhost:8090}

ok()   { printf '  \033[32m✔\033[0m %s\n' "$1"; }
fail() { printf '  \033[31m✘\033[0m %s\n' "$1"; exit 1; }

echo "Проверка стенда:"
curl -fsS "$API/actuator/health" | grep -q '"UP"' && ok "api: health UP" || fail "api недоступен"
curl -fsS "$MOCKS/actuator/health" | grep -q '"UP"' && ok "integration-mocks: health UP" || fail "integration-mocks недоступен"
curl -fsS "$CLIENT/healthz" > /dev/null && ok "client-web: nginx отвечает" || fail "client-web недоступен"
curl -fsS "$BANK/healthz" > /dev/null && ok "bank-web: nginx отвечает" || fail "bank-web недоступен"
curl -fsS "$CLIENT/api/v1/system/info" | grep -q 'schemaVersion' && ok "client-web → api → БД: прокси работает" || fail "прокси client-web → api"
curl -fsS "$BANK/api/v1/system/info" | grep -q 'schemaVersion' && ok "bank-web → api → БД: прокси работает" || fail "прокси bank-web → api"
curl -fsS "$API/v3/api-docs" | grep -q '"openapi"' && ok "OpenAPI-спецификация доступна" || fail "нет OpenAPI"
echo "Готово."
