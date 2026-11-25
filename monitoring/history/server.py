"""Внутренний приёмник измерений. Без доступа к рабочей БД и исходному коду."""
import hashlib
import hmac
import json
import math
import os
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from uuid import UUID
from datetime import datetime

import psycopg
from psycopg import sql
from psycopg.types.json import Jsonb

MAX_BODY = 16 * 1024 * 1024


def connect():
    return psycopg.connect(os.environ["DATABASE_URL"], connect_timeout=5)


def validate_run(data):
    if not isinstance(data, dict):
        raise ValueError("Run must be an object")
    UUID(data["id"])
    captured = datetime.fromisoformat(data["captured_at"])
    if captured.tzinfo is None:
        raise ValueError("Timestamp must include timezone")
    for key in ("commit", "branch", "environment", "methodology"):
        if not isinstance(data[key], str) or not 1 <= len(data[key]) <= 200:
            raise ValueError(f"Invalid {key}")
    if data["kind"] not in ("code", "performance", "browser", "ci"):
        raise ValueError("Invalid kind")
    if data.get("status", "ok") not in ("ok", "failed", "partial"):
        raise ValueError("Invalid status")
    if not isinstance(data["conditions"], dict):
        raise ValueError("Invalid conditions")
    json.dumps(data['conditions'], allow_nan=False)
    json.dumps(data.get('details', {}), allow_nan=False)
    if not isinstance(data["measurements"], list):
        raise ValueError("Measurements must be a list")
    if len(data["measurements"]) > 100_000:
        raise ValueError("Too many measurements")
    seen = set()
    for m in data["measurements"]:
        if not isinstance(m, dict):
            raise ValueError("Invalid measurement")
        for key in ("component", "entity", "metric", "unit"):
            if not isinstance(m[key], str) or not 1 <= len(m[key]) <= 500:
                raise ValueError(f"Invalid measurement {key}")
        if isinstance(m["value"], bool) or not isinstance(m["value"], (int, float)) or not math.isfinite(m["value"]):
            raise ValueError("Non-finite measurement")
        key = (m["component"], m["entity"], m["metric"])
        if key in seen:
            raise ValueError("Duplicate measurement")
        seen.add(key)


def fingerprint(conditions):
    return hashlib.sha256(json.dumps(conditions, sort_keys=True, separators=(",", ":")).encode()).hexdigest()


def save_run(data):
    validate_run(data)
    with connect() as conn:
        # Идемпотентная повторная отправка, но существующий результат не переписывается.
        inserted = conn.execute("""
            INSERT INTO runs(id, commit_id, branch, kind, environment, methodology, fingerprint, conditions, status, captured_at)
            VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s) ON CONFLICT DO NOTHING RETURNING id
        """, (data["id"], data["commit"], data["branch"], data["kind"], data["environment"],
              data["methodology"], fingerprint(data["conditions"]), Jsonb(data["conditions"]), data.get("status", "ok"), data["captured_at"])).fetchone()
        if not inserted:
            return
        with conn.cursor() as cur:
            cur.executemany("INSERT INTO measurements VALUES (%s,%s,%s,%s,%s,%s)", [
                (data["id"], m["component"], m["entity"], m["metric"], m["value"], m["unit"])
                for m in data["measurements"]
            ])
        conn.execute("INSERT INTO details VALUES (%s,%s)", (data["id"], Jsonb(data.get("details", {}))))


class Handler(BaseHTTPRequestHandler):
    def reply(self, status, value):
        body = json.dumps(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path != "/health":
            return self.reply(404, {"error": "not found"})
        try:
            with connect() as conn:
                conn.execute("SELECT 1")
            self.reply(200, {"status": "UP"})
        except psycopg.Error:
            self.reply(503, {"status": "DOWN"})

    def do_POST(self):
        if not hmac.compare_digest(self.headers.get("Authorization", ""), "Bearer " + os.environ["INGEST_TOKEN"]):
            return self.reply(401, {"error": "unauthorized"})
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if not 0 < length <= MAX_BODY:
                return self.reply(413, {"error": "invalid body size"})
            data = json.loads(self.rfile.read(length))
            if self.path == "/runs":
                save_run(data)
            elif self.path == "/deployments":
                UUID(data["id"])
                with connect() as conn:
                    conn.execute("INSERT INTO deployments(id,commit_id,environment) VALUES (%s,%s,%s) ON CONFLICT DO NOTHING",
                                 (data["id"], data["commit"], data["environment"]))
            else:
                return self.reply(404, {"error": "not found"})
            self.reply(201, {"id": data["id"]})
        except (ValueError, KeyError, TypeError) as exc:
            self.reply(400, {"error": str(exc)})
        except psycopg.Error:
            self.log_error("database write failed")
            self.reply(503, {"error": "database unavailable"})


if __name__ == "__main__":
    if len(os.environ.get("INGEST_TOKEN", "")) < 32:
        raise SystemExit("INGEST_TOKEN must have at least 32 characters")
    with connect() as conn:
        conn.execute(Path("schema.sql").read_text())
        conn.execute(sql.SQL("ALTER ROLE metrics_reader PASSWORD {}").format(sql.Literal(os.environ["READER_PASSWORD"])))
    ThreadingHTTPServer(("0.0.0.0", 8080), Handler).serve_forever()
