#!/usr/bin/env bash
# Запускается по SSH: архив уже загружен в /tmp, настройки находятся вне релизов.
set -euo pipefail
commit=${1:?commit required}
run=${2:?run id required}
[[ "$commit" =~ ^[0-9a-f]{40}$ && "$run" =~ ^[0-9]+-[0-9]+$ ]] || { echo 'Invalid release identifier' >&2; exit 1; }
app_builds=${4:-all}
monitoring_builds=${5:-all}
push_base=${6:-}
root="$HOME/sigmabank"
archive="/tmp/sigmabank-${run}.tar"
secrets_tmp="/tmp/sigmabank-${run}"
secrets_archive="$secrets_tmp/monitoring-secrets.tar"
release="$root/releases/${commit}-${run}"
env_file="$root/shared/.env"
[[ -f "$env_file" && -f "$archive" && -f "$secrets_archive" ]] || { echo 'Missing shared/.env, release archive, or monitoring secrets archive' >&2; exit 1; }
mkdir -p "$root/releases"
# Блокировка действует и для ручных запусков, и после обрыва SSH-клиента.
exec 9>"$root/deploy.lock"
flock -w 3600 9 || { echo 'Timed out waiting for another deployment' >&2; exit 1; }
# Список образов CI покрывает только изменения после push_base. Если доставка
# отстала, существующие теги тоже могут указывать на старые сборки.
current_release=$(readlink "$root/current" || true)
if [[ ! -d "$root/current" || ! "$push_base" =~ ^[0-9a-f]{40}$ || "${current_release##*/}" != "$push_base"-* ]]; then
  echo 'Building all images because the deployed release does not match the push base.'
  app_builds=all
  monitoring_builds=all
fi
# Сохраняем только публичный адрес. Серверный .env с паролями имеет приоритет.
public_env="$root/shared/public-ip.env"
if [[ -n "${3:-}" ]]; then
  [[ "$3" =~ ^[0-9a-fA-F:.]+$ ]] || { echo 'Invalid PUBLIC_IP' >&2; exit 1; }
  temporary_env=$(mktemp "$root/shared/public-ip.XXXXXXXX")
  printf 'PUBLIC_IP=%s\n' "$3" > "$temporary_env"
  mv -f "$temporary_env" "$public_env"
else
  touch "$public_env"
fi
mkdir -p "$release"
tar -xf "$archive" -C "$release"
rm -f "$archive"
monitoring_shared="$root/shared/monitoring"
mkdir -p "$monitoring_shared"
chmod 700 "$monitoring_shared"
tar -xf "$secrets_archive" -C "$monitoring_shared"
chmod 644 "$monitoring_shared/telegram-bot-token" "$monitoring_shared/telegram-chat-id" "$monitoring_shared/monitoring-heartbeat-curl.conf"
chmod 600 "$monitoring_shared/runtime.env"
# Секрет из Actions сохраняется вне релизов и передаётся Compose через окружение.
# Если secret ещё не настроен, остаётся прежний источник — shared/.env.
registry_key_file="$monitoring_shared/kontragentpro-api-key"
if [[ -f "$registry_key_file" ]]; then
  chmod 600 "$registry_key_file"
  KONTRAGENTPRO_API_KEY=$(cat "$registry_key_file")
  [[ -n "$KONTRAGENTPRO_API_KEY" && "$KONTRAGENTPRO_API_KEY" != *$'\n'* && "$KONTRAGENTPRO_API_KEY" != *$'\r'* ]] || { echo 'Invalid KONTRAGENTPRO_API_KEY format' >&2; exit 1; }
  export KONTRAGENTPRO_API_KEY
  echo 'Registry API key loaded from shared secret file.'
fi
telegram_bot_token=$(tr -d '\r\n' < "$monitoring_shared/telegram-bot-token")
telegram_chat_id=$(tr -d '\r\n' < "$monitoring_shared/telegram-chat-id")
[[ "$telegram_bot_token" =~ ^[0-9]+:[A-Za-z0-9_-]+$ && "$telegram_chat_id" =~ ^-?[0-9]+$ ]] || { echo 'Invalid Telegram bot token or chat ID' >&2; exit 1; }
# Контексты ../backend и ../frontend считаются от каталога compose-файла (deploy/).
compose=(docker compose --project-name smart-credit --env-file "$public_env" --env-file "$env_file" -f "$release/deploy/compose.production.yml")
diagnostics() {
  status=$?
  trap - EXIT
  rm -rf "$secrets_tmp"
  rm -f "$archive"
  if (( status != 0 )); then
    printf 'Release %s failed (exit %s)\n' "$commit" "$status" >&2
    "${compose[@]}" ps --all >&2 || true
    "${compose[@]}" logs --no-color --tail=100 >&2 || true
    if declare -p monitoring_compose >/dev/null 2>&1; then
      "${monitoring_compose[@]}" ps --all --format 'table {{.Service}}\t{{.State}}\t{{.Health}}' >&2 || true
    fi
  fi
  exit "$status"
}
trap diagnostics EXIT
export APP_COMMIT="$commit"
"${compose[@]}" config --quiet
if [[ "$app_builds" == all ]]; then
  "${compose[@]}" build
elif [[ "$app_builds" != none ]]; then
  IFS=, read -r -a requested_builds <<< "$app_builds"
  allowed_builds=(api integration-mocks client-web bank-web document-backup gateway docs)
  for service in "${requested_builds[@]}"; do
    [[ " ${allowed_builds[*]} " == *" $service "* ]] || { echo "Invalid image build target: $service" >&2; exit 1; }
  done
  "${compose[@]}" build "${requested_builds[@]}"
fi
# --wait ожидает живые контейнеры: одноразовый llm-init с exit 0 иначе считается сбоем.
"${compose[@]}" up -d --no-build --wait --wait-timeout 300 postgres integration-mocks api document-backup client-web bank-web docs llm gateway certbot
# Скрипт передаётся через bash -s: контейнер не должен читать оставшиеся команды из stdin.
"${compose[@]}" run --rm --no-deps -T --interactive=false llm-init
# Проверяем публично доверенный IP-сертификат локально, в том числе на сервере за NAT.
public_ip=$("${compose[@]}" exec -T gateway printenv PUBLIC_IP </dev/null)
authority="$public_ip"
if [[ "$public_ip" == *:* ]]; then authority="[$public_ip]"; fi
for port in 443 8444 8445 8446 8447; do
  url="https://${authority}:${port}"
  check=(curl --fail --silent --show-error --noproxy '*' --max-time 10 --connect-to ":${port}:127.0.0.1:${port}")
  # При первой установке HTTP-01 уже доступен, HTTPS появится после выпуска сертификата.
  "${check[@]}" --retry 60 --retry-delay 5 --retry-max-time 300 --retry-all-errors -o /dev/null "$url/healthz"
  "${check[@]}" "$url/api/v1/system/info" | grep -q 'schemaVersion'
done
# The documentation origin serves static pages, without the application API.
for path in healthz '' architecture/; do
  curl --fail --silent --show-error --noproxy '*' --max-time 10 \
    --connect-to ':8448:127.0.0.1:8448' \
    --retry 60 --retry-delay 5 --retry-max-time 300 --retry-all-errors \
    -o /dev/null "https://${authority}:8448/$path"
done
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
  while IFS='=' read -r name value; do
    # Старые HTTP defaults больше не описывают внешний HTTPS-стенд.
    case "$name:$value" in
      PUBLIC_API_URL:http://api:8080/actuator/health/readiness) value="https://$authority/api/v1/system/info" ;;
      PUBLIC_CLIENT_URL:http://client-web:8080/) value="https://$authority/" ;;
      PUBLIC_BANK_URL:http://bank-web:8080/) value="https://$authority:8444/" ;;
    esac
    printf '%s=%s\n' "$name" "$value"
  done < "$monitoring_shared/runtime.env"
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
monitoring_compose=(docker compose --project-name sigma-metrics --env-file "$monitoring_env" -f "$release/monitoring/compose.yml")
"${monitoring_compose[@]}" config --quiet
if [[ "$monitoring_builds" == all ]]; then
  "${monitoring_compose[@]}" build
elif [[ "$monitoring_builds" == history ]]; then
  "${monitoring_compose[@]}" build history
elif [[ "$monitoring_builds" != none ]]; then
  echo "Invalid monitoring build target: $monitoring_builds" >&2
  exit 1
fi
"${monitoring_compose[@]}" up -d --no-build --wait --wait-timeout 180
# После замены файлов секретов пересоздаём только их потребителей и ждём новые контейнеры.
"${monitoring_compose[@]}" up -d --no-deps --force-recreate --wait --wait-timeout 180 alertmanager monitoring-watchdog

check_monitoring_ready() {
  local service="$1" container_port="$2" binding code
  binding=$("${monitoring_compose[@]}" port "$service" "$container_port" </dev/null)
  [[ "$binding" =~ ^127[.]0[.]0[.]1:[0-9]+$ ]] || { echo "Missing loopback binding for $service" >&2; return 1; }
  code=$(curl --noproxy '*' --fail --silent --show-error --max-time 5 \
    --retry 30 --retry-delay 2 --retry-max-time 60 --retry-all-errors \
    -o /dev/null -w '%{http_code}' "http://$binding/-/ready" </dev/null) || {
    echo "Readiness check failed for $service" >&2
    return 1
  }
  [[ "$code" == 200 ]] || { echo "$service readiness returned HTTP $code" >&2; return 1; }
}
check_monitoring_ready prometheus 9090
check_monitoring_ready alertmanager 9093
ln -sfn "$release" "$root/current"
printf 'Release %s is healthy\n' "$commit"
