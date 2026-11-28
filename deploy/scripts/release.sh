#!/usr/bin/env bash
# Запускается по SSH: архив уже загружен в /tmp, настройки находятся вне релизов.
set -euo pipefail
commit=${1:?commit required}
run=${2:?run id required}
[[ "$commit" =~ ^[0-9a-f]{40}$ && "$run" =~ ^[0-9]+-[0-9]+$ ]] || { echo 'Invalid release identifier' >&2; exit 1; }
root="$HOME/sigmabank"
archive="/tmp/sigmabank-${run}.tar"
release="$root/releases/${commit}-${run}"
env_file="$root/shared/.env"
[[ -f "$env_file" && -f "$archive" ]] || { echo 'Missing shared/.env or release archive' >&2; exit 1; }
mkdir -p "$root/releases"
# Блокировка действует и для ручных запусков, и после обрыва SSH-клиента.
exec 9>"$root/deploy.lock"
flock -w 3600 9 || { echo 'Timed out waiting for another deployment' >&2; exit 1; }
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
# Контексты ../backend и ../frontend считаются от каталога compose-файла (deploy/).
compose=(docker compose --project-name smart-credit --env-file "$public_env" --env-file "$env_file" -f "$release/deploy/compose.production.yml")
diagnostics() {
  status=$?
  trap - EXIT
  if (( status != 0 )); then
    printf 'Release %s failed (exit %s)\n' "$commit" "$status" >&2
    "${compose[@]}" ps --all >&2 || true
    "${compose[@]}" logs --no-color --tail=100 >&2 || true
  fi
  exit "$status"
}
trap diagnostics EXIT
export APP_COMMIT="$commit"
"${compose[@]}" config --quiet
# Не трогаем работающие контейнеры, пока сборка всех образов не завершилась.
"${compose[@]}" build
# --wait ожидает живые контейнеры: одноразовый llm-init с exit 0 иначе считается сбоем.
"${compose[@]}" up -d --no-build --wait --wait-timeout 300 postgres integration-mocks api client-web bank-web llm gateway certbot
# Скрипт передаётся через bash -s: контейнер не должен читать оставшиеся команды из stdin.
"${compose[@]}" run --rm --no-deps -T --interactive=false llm-init
# Проверяем публично доверенный IP-сертификат локально, в том числе на сервере за NAT.
public_ip=$("${compose[@]}" exec -T gateway printenv PUBLIC_IP </dev/null)
authority="$public_ip"
if [[ "$public_ip" == *:* ]]; then authority="[$public_ip]"; fi
for port in 443 8444 8445 8446; do
  url="https://${authority}:${port}"
  check=(curl --fail --silent --show-error --noproxy '*' --max-time 10 --connect-to ":${port}:127.0.0.1:${port}")
  # При первой установке HTTP-01 уже доступен, HTTPS появится после выпуска сертификата.
  "${check[@]}" --retry 60 --retry-delay 5 --retry-max-time 300 --retry-all-errors -o /dev/null "$url/healthz"
  "${check[@]}" "$url/api/v1/system/info" | grep -q 'schemaVersion'
done
ln -sfn "$release" "$root/current"
printf 'Release %s is healthy\n' "$commit"
