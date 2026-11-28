#!/bin/sh
set -eu

archive=${1:?Usage: restore.sh BACKUP.tar.gz.enc [OUTPUT_DIR]}
output=${2:-./restore-output}
key_file=${BACKUP_KEY_FILE:-/run/backup-keys/backup.key}
mac_file="${archive}.hmac"
temp_dir=$(mktemp -d)
trap 'rm -rf "$temp_dir"' EXIT HUP INT TERM

python3 - "$archive" "$mac_file" "$key_file" <<'PY'
import hashlib, hmac, pathlib, sys
archive, mac_file, key_file = map(pathlib.Path, sys.argv[1:])
keys = key_file.read_bytes().splitlines()
expected = mac_file.read_text(encoding="ascii").strip()
actual_digest = hmac.new(keys[1], digestmod=hashlib.sha256)
with archive.open("rb") as source:
    for chunk in iter(lambda: source.read(1024 * 1024), b""):
        actual_digest.update(chunk)
actual = actual_digest.hexdigest()
if not hmac.compare_digest(expected, actual):
    raise SystemExit("Backup HMAC verification failed")
PY

openssl enc -d -aes-256-cbc -pbkdf2 -iter 310000 -pass "file:${key_file}" -in "$archive" -out "$temp_dir/snapshot.tar.gz"
mkdir -p "$output"
tar -xzf "$temp_dir/snapshot.tar.gz" -C "$output"
printf 'Verified snapshot extracted to %s\n' "$output"
printf 'Restore database.dump with pg_restore, then restore documents while the API is stopped.\n'
