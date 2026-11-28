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
mkdir -p "$release"
tar -xf "$archive" -C "$release"
rm -f "$archive"
# Контексты ../backend и ../frontend считаются от каталога compose-файла (deploy/).
compose=(docker compose --project-name smart-credit --env-file "$env_file" -f "$release/deploy/compose.production.yml")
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
"${compose[@]}" up -d --no-build --wait --wait-timeout 300 postgres integration-mocks api client-web bank-web llm
# Скрипт передаётся через bash -s: контейнер не должен читать оставшиеся команды из stdin.
"${compose[@]}" run --rm --no-deps -T --interactive=false llm-init
curl -fsS --max-time 10 http://127.0.0.1/healthz >/dev/null
curl -fsS --max-time 10 http://127.0.0.1:8081/healthz >/dev/null
curl -fsS --max-time 10 http://127.0.0.1:3001/healthz >/dev/null
curl -fsS --max-time 10 http://127.0.0.1/api/v1/system/info | grep -q 'schemaVersion'
curl -fsS --max-time 10 http://127.0.0.1:3001/api/v1/system/info | grep -q 'schemaVersion'
ln -sfn "$release" "$root/current"
printf 'Release %s is healthy\n' "$commit"
