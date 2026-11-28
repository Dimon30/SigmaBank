#!/usr/bin/env python3
import hashlib
import hmac
import os
import subprocess
import sys
import tarfile
import tempfile
import time
from datetime import datetime, time as day_time, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

import psycopg

LOCK_ID = 88331473
BACKUP_DIR = Path(os.getenv("BACKUP_DIR", "/backups"))
KEY_FILE = Path(os.getenv("BACKUP_KEY_FILE", "/run/backup-keys/backup.key"))
DOCS_DIR = Path(os.getenv("DOCUMENTS_DIR", "/data/documents"))
TIMEZONE = ZoneInfo(os.getenv("TZ", "Europe/Moscow"))
RETENTION_DAYS = int(os.getenv("BACKUP_RETENTION_DAYS", "30"))


def db_config():
    return {
        "host": os.getenv("PGHOST", "postgres"),
        "port": os.getenv("PGPORT", "5432"),
        "dbname": os.environ["PGDATABASE"],
        "user": os.environ["PGUSER"],
        "password": os.environ["PGPASSWORD"],
        "connect_timeout": 10,
    }


def run_backup():
    BACKUP_DIR.mkdir(parents=True, exist_ok=True)
    key_lines = KEY_FILE.read_bytes().splitlines()
    if len(key_lines) < 2:
        raise RuntimeError("Backup key must contain separate encryption and HMAC keys")
    now = datetime.now(TIMEZONE)
    stamp = now.strftime("%Y%m%d-%H%M%S-%z")
    final = BACKUP_DIR / f"sigmabank-{stamp}.tar.gz.enc"
    with tempfile.TemporaryDirectory(prefix="sigmabank-backup-") as tmp:
        work = Path(tmp)
        with psycopg.connect(**db_config(), autocommit=True) as connection:
            connection.execute("select pg_advisory_lock(%s)", (LOCK_ID,))
            try:
                subprocess.run([
                    "pg_dump", "--format=custom", "--no-owner", "--host", db_config()["host"],
                    "--port", db_config()["port"], "--username", db_config()["user"],
                    "--dbname", db_config()["dbname"], "--file", str(work / "database.dump"),
                ], check=True, env=os.environ.copy())
                with tarfile.open(work / "snapshot.tar.gz", "w:gz") as archive:
                    archive.add(work / "database.dump", arcname="database.dump")
                    archive.add(DOCS_DIR, arcname="documents", filter=lambda item: None if Path(item.name).name == ".tmp" else item)
                subprocess.run([
                    "openssl", "enc", "-aes-256-cbc", "-salt", "-pbkdf2", "-iter", "310000",
                    "-pass", f"file:{KEY_FILE}", "-in", str(work / "snapshot.tar.gz"), "-out", str(work / "snapshot.enc"),
                ], check=True)
            finally:
                connection.execute("select pg_advisory_unlock(%s)", (LOCK_ID,))
        digest = hmac.new(key_lines[1], digestmod=hashlib.sha256)
        with (work / "snapshot.enc").open("rb") as encrypted:
            for chunk in iter(lambda: encrypted.read(1024 * 1024), b""):
                digest.update(chunk)
        mac = digest.hexdigest() + "\n"
        os.replace(work / "snapshot.enc", final)
        os.chmod(final, 0o600)
        mac_path = final.with_suffix(final.suffix + ".hmac")
        mac_path.write_text(mac, encoding="ascii")
        os.chmod(mac_path, 0o600)
    cutoff = time.time() - RETENTION_DAYS * 86400
    for path in BACKUP_DIR.glob("sigmabank-*"):
        if path.stat().st_mtime < cutoff:
            path.unlink(missing_ok=True)
    print(f"created encrypted database and document snapshot: {final.name}", flush=True)


def next_run(now):
    candidate = datetime.combine(now.date(), day_time(3, 15), TIMEZONE)
    if candidate <= now:
        candidate = datetime.combine(now.date() + timedelta(days=1), day_time(3, 15), TIMEZONE)
    return candidate


def main():
    if "--run-once" in sys.argv:
        run_backup()
        return
    while True:
        now = datetime.now(TIMEZONE)
        time.sleep(max(1, (next_run(now) - now).total_seconds()))
        while True:
            try:
                run_backup()
                break
            except Exception as error:
                print(f"backup failed; retrying in five minutes: {error}", file=sys.stderr, flush=True)
                time.sleep(300)


if __name__ == "__main__":
    main()
