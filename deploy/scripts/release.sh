#!/usr/bin/env bash
# Запускается по SSH: архив уже загружен в /tmp, настройки находятся вне релизов.
set -euo pipefail
commit=${1:?commit required}
run=${2:?run id required}
[[ "$commit" =~ ^[0-9a-f]{40}$ && "$run" =~ ^[0-9]+-[0-9]+$ ]] || { echo 'Invalid release identifier' >&2; exit 1; }
root="$HOME/sigmabank"
archive="/tmp/sigmabank-${run}.tar"
secrets_tmp="/tmp/sigmabank-${run}"
secrets_archive="$secrets_tmp/monitoring-secrets.tar"
release="$root/releases/${commit}-${run}"
env_file="$root/shared/.env"
trap 'rm -rf "$secrets_tmp" "$archive"' EXIT
[[ -f "$env_file" && -f "$archive" && -f "$secrets_archive" ]] || { echo 'Missing shared/.env, release archive, or monitoring secrets archive' >&2; exit 1; }
mkdir -p "$root/releases" "$release"
tar -xf "$archive" -C "$release"
monitoring_shared="$root/shared/monitoring"
mkdir -p "$monitoring_shared"
chmod 700 "$monitoring_shared"
tar -xf "$secrets_archive" -C "$monitoring_shared"
chmod 644 "$monitoring_shared/telegram-bot-token" "$monitoring_shared/telegram-chat-id" "$monitoring_shared/monitoring-heartbeat-curl.conf"
chmod 600 "$monitoring_shared/runtime.env"
telegram_bot_token=$(tr -d '\r\n' < "$monitoring_shared/telegram-bot-token")
telegram_chat_id=$(tr -d '\r\n' < "$monitoring_shared/telegram-chat-id")
[[ "$telegram_bot_token" =~ ^[0-9]+:[A-Za-z0-9_-]+$ && "$telegram_chat_id" =~ ^-?[0-9]+$ ]] || { echo 'Invalid Telegram bot token or chat ID' >&2; exit 1; }
compose=(docker compose --project-name smart-credit --project-directory "$release" --env-file "$env_file" -f "$release/deploy/compose.production.yml")
export APP_COMMIT="$commit"
"${compose[@]}" config --quiet
"${compose[@]}" up -d --build --wait --wait-timeout 300
curl -fsS --max-time 10 http://127.0.0.1/healthz >/dev/null
curl -fsS --max-time 10 http://127.0.0.1:8081/healthz >/dev/null
curl -fsS --max-time 10 http://127.0.0.1:3001/healthz >/dev/null
curl -fsS --max-time 10 http://127.0.0.1/api/v1/system/info | grep -q 'schemaVersion'
curl -fsS --max-time 10 http://127.0.0.1:3001/api/v1/system/info | grep -q 'schemaVersion'

monitoring_env="$root/shared/monitoring.env"
read_setting() {
  local key="$1"
  if [[ -f "$monitoring_env" ]]; then
    awk -F= -v key="$key" '$1 == key { value = substr($0, index($0, "=") + 1) } END { print value }' "$monitoring_env"
  fi
}
random_secret() {
  od -An -N24 -tx1 /dev/urandom | tr -d ' \n'
}
metrics_db_password=$(read_setting METRICS_DB_PASSWORD)
metrics_reader_password=$(read_setting METRICS_READER_PASSWORD)
metrics_ingest_token=$(read_setting METRICS_INGEST_TOKEN)
grafana_password=$(read_setting GRAFANA_PASSWORD)
[[ -n "$metrics_db_password" ]] || metrics_db_password=$(random_secret)
[[ -n "$metrics_reader_password" ]] || metrics_reader_password=$(random_secret)
[[ -n "$metrics_ingest_token" ]] || metrics_ingest_token=$(random_secret)
[[ -n "$grafana_password" ]] || grafana_password=$(random_secret)
monitoring_env_tmp="$monitoring_env.tmp"
{
  cat "$monitoring_shared/runtime.env"
  printf 'METRICS_DB_PASSWORD=%s\n' "$metrics_db_password"
  printf 'METRICS_READER_PASSWORD=%s\n' "$metrics_reader_password"
  printf 'METRICS_INGEST_TOKEN=%s\n' "$metrics_ingest_token"
  printf 'GRAFANA_PASSWORD=%s\n' "$grafana_password"
  printf 'TELEGRAM_BOT_TOKEN_FILE=%s/telegram-bot-token\n' "$monitoring_shared"
  printf 'TELEGRAM_CHAT_ID_FILE=%s/telegram-chat-id\n' "$monitoring_shared"
  printf 'MONITORING_HEARTBEAT_CURL_CONFIG_FILE=%s/monitoring-heartbeat-curl.conf\n' "$monitoring_shared"
  printf 'ALERTMANAGER_CONFIG_FILE=%s/alertmanager.yml\n' "$release/monitoring"
} > "$monitoring_env_tmp"
chmod 600 "$monitoring_env_tmp"
mv "$monitoring_env_tmp" "$monitoring_env"
monitoring_compose=(docker compose --project-name sigma-metrics --project-directory "$release" --env-file "$monitoring_env" -f "$release/monitoring/compose.yml")
"${monitoring_compose[@]}" config --quiet
"${monitoring_compose[@]}" up -d --build --wait --wait-timeout 180
"${monitoring_compose[@]}" up -d --force-recreate alertmanager monitoring-watchdog
curl -fsS --max-time 10 http://127.0.0.1:9090/-/ready >/dev/null
curl -fsS --max-time 10 http://127.0.0.1:9093/-/ready >/dev/null
ln -sfn "$release" "$root/current"
printf 'Release %s is healthy\n' "$commit"
