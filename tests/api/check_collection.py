#!/usr/bin/env python3
"""Прогон коллекции docs/api/SigmaBank.postman_collection.json по стенду — только стандартная библиотека Python.

Запросы выполняются по порядку: подставляются переменные {{...}} и {{$guid}}, переменные сохраняются
по шаблону pm.collectionVariables.set('name', pm.response.json().path). Шаги «Статус…» ждут, пока
конвейер дойдёт до нужного статуса; загрузка файла берёт скан, скачанный предыдущим запросом.
Использование: python3 tests/api/check_collection.py
"""
import json
import os
from contract import Contracts
import pathlib
import re
import sys
import time
import urllib.error
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parents[2]
COLLECTION = json.loads((ROOT / "docs/api/SigmaBank.postman_collection.json").read_text(encoding="utf-8"))
FINAL = {"APPROVED", "COUNTER_OFFER", "REJECTED", "MANUAL_REVIEW", "INFO_REQUESTED"}
WAIT = {
    "Статус заявки (повторять до решения ~10 с)": FINAL,
    "Статус: ждём «Нужны данные» (~10 с)": {"INFO_REQUESTED"},
    "Решение после документов": FINAL - {"INFO_REQUESTED"},
    "Статус: ждём рассмотрения специалистом (~10 с)": {"MANUAL_REVIEW"},
    "Клиент видит решение": {"APPROVED"},
}
# Повторный прогон: компания уже зарегистрирована — 409 ожидаем
ALLOWED = {"Регистрация представителя": {409}}
SAVE = re.compile(r"pm\.collectionVariables\.set\('(\w+)', pm\.response\.json\(\)([\w.\[\]]*)\)")

variables = {v["key"]: v["value"] for v in COLLECTION["variable"]}
variables['baseUrl'] = os.environ.get('API_URL', 'http://localhost:8080').rstrip('/') + '/api/v1'
variables['mocksUrl'] = os.environ.get('MOCKS_URL', 'http://localhost:8090').rstrip('/')
contracts = None
last_binary = b""


def substitute(text):
    text = text.replace("{{$guid}}", str(uuid.uuid4()))
    return re.sub(r"\{\{(\w+)\}\}", lambda m: str(variables.get(m.group(1), m.group(0))), text)


def multipart(fields):
    boundary = uuid.uuid4().hex
    parts = []
    for field in fields:
        name = field["key"]
        if field.get("type") == "file":
            src = field.get("src") or ""
            content = (ROOT / src).read_bytes() if src else last_binary
            filename = pathlib.Path(src).name if src else "declaration-scan.png"
            content_type = "image/png"
            header = (f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; '
                      f'filename="{filename}"\r\nContent-Type: {content_type}\r\n\r\n').encode()
            parts.append(header + content + b"\r\n")
        else:
            value = substitute(field.get("value", ""))
            content_type = field.get("contentType")
            header = f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n'
            if content_type:
                header += f"Content-Type: {content_type}\r\n"
            parts.append(header.encode() + b"\r\n" + value.encode() + b"\r\n")
    body = b"".join(parts) + f"--{boundary}--\r\n".encode()
    return body, f"multipart/form-data; boundary={boundary}"


def send(item):
    global last_binary
    r = item["request"]
    url = substitute(r["url"]["raw"])
    headers = {h["key"]: substitute(h["value"]) for h in r["header"]}
    data = None
    if r.get("body", {}).get("mode") == "raw":
        data = substitute(r["body"]["raw"]).encode()
    elif r.get("body", {}).get("mode") == "formdata":
        data, headers["Content-Type"] = multipart(r["body"].get("formdata", []))
    req = urllib.request.Request(url, data=data, method=r["method"], headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            payload = resp.read()
            if contracts: contracts.validate(r['method'], url, resp.status, resp.headers.get("Content-Type", ""), payload)
            return resp.status, resp.headers.get("Content-Type", ""), payload
    except urllib.error.HTTPError as e:
        payload = e.read()
        if contracts: contracts.validate(r['method'], url, e.code, e.headers.get("Content-Type", ""), payload)
        return e.code, e.headers.get("Content-Type", ""), payload


def run(item):
    global last_binary
    status, ctype, body = send(item)
    targets = WAIT.get(item["name"])
    started = time.time()
    while targets and status == 200 and json.loads(body).get("details", {}).get("identity", {}).get("status") not in targets and time.time() - started < 90:
        time.sleep(1)
        status, ctype, body = send(item)
    ok = 200 <= status < 300 or status in ALLOWED.get(item["name"], set())
    if targets and ok:
        ok = json.loads(body).get("details", {}).get("identity", {}).get("status") in targets
    if ok and "json" in ctype and body:
        data = json.loads(body)
        for event in item.get("event", []):
            for line in event["script"]["exec"]:
                m = SAVE.search(line)
                if m:
                    value = data
                    for part in filter(None, re.split(r"[.\[\]]", m.group(2))):
                        value = value[int(part)] if part.isdigit() else value[part]
                    variables[m.group(1)] = value
    elif ok:
        last_binary = body
    note = ""
    if ok and "json" in ctype and body:
        data = json.loads(body)
        if isinstance(data, dict) and "details" in data and "credit" in data:
            identity = data["details"]["identity"]
            note = f"{identity['number']} → {identity['status']}"
        elif isinstance(data, dict) and data.get("kind") in ("USN_DECLARATION", "INCOME_STATEMENT"):
            note = f"{data['statusTitle']}, {data.get('method')}, выручка {data.get('revenue')}"
    elif not ok:
        note = body.decode(errors="replace")[:200]
    return ok, status, note


def main():
    global contracts
    contracts = Contracts([os.environ.get('API_URL', 'http://localhost:8080'), variables['mocksUrl']])
    failed = 0
    try:
        for folder in COLLECTION["item"]:
            print(folder["name"])
            for item in folder["item"]:
                ok, status, note = run(item)
                failed += 0 if ok else 1
                mark = "\033[32m✔\033[0m" if ok else "\033[31m✘\033[0m"
                print(f"  {mark} {status} {item['name']}" + (f" · {note}" if note else ""))
    finally:
        contracts.save()
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
