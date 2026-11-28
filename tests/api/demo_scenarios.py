#!/usr/bin/env python3
"""Сквозная проверка демо-сценариев через API (только стандартная библиотека Python).

Для каждой демо-персоны: вход → черновик → данные заявки → отправка → ожидание решения конвейера.
Седьмой сценарий — документы: «Лён» отвечает на запрос банка сканом декларации по УСН
из бухгалтерии; скан распознаётся OCR внутри контейнера api, выручка подтверждается, решение — по существу.
Использование: python3 tests/api/demo_scenarios.py [--api http://localhost:8080] [--only demo-coffee]
"""
from api_views import response_view

import argparse
import json
import sys
import time
import urllib.error
import urllib.request
import uuid

SCENARIOS = [
    # логин, продукт, сумма, срок, цель, выручка, прибыль, платежи, доп. поля формы, ожидаемые исходы
    ("demo-coffee", "EXPRESS", 1_500_000, 24, "WORKING_CAPITAL", 9_600_000, 1_450_000, 38_000, {}, {"APPROVED"}),
    ("demo-metal", "INVESTMENT", 20_000_000, 60, "EQUIPMENT", 86_400_000, 7_400_000, 405_000,
     {"collateral": {"type": "EQUIPMENT", "value": 22_000_000, "description": "Обрабатывающий центр"}}, {"MANUAL_REVIEW"}),
    ("demo-trans", "WORKING_CAPITAL", 12_000_000, 24, "WORKING_CAPITAL", 31_000_000, 1_900_000, 350_000,
     {"guarantee": {"ownerGuarantee": True}}, {"COUNTER_OFFER"}),
    ("demo-market", "EXPRESS", 5_000_000, 24, "WORKING_CAPITAL", 14_000_000, 1_200_000, 0, {}, {"INFO_REQUESTED"}),
    ("demo-stroy", "WORKING_CAPITAL", 8_000_000, 24, "CONTRACT", 58_000_000, 600_000, 720_000,
     {"guarantee": {"ownerGuarantee": True}}, {"REJECTED"}),
    ("demo-soft", "EXPRESS", 3_000_000, 24, "EXPANSION", 42_000_000, 6_800_000, 0, {}, {"MANUAL_REVIEW"}),
]

FINAL = {"APPROVED", "COUNTER_OFFER", "REJECTED", "INFO_REQUESTED", "MANUAL_REVIEW"}


def raw(api, method, path, token=None, data=None, content_type="application/json", headers=None):
    req = urllib.request.Request(f"{api}/api/v1{path}", data=data, method=method)
    req.add_header("Content-Type", content_type)
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.read()
    except urllib.error.HTTPError as e:
        raise SystemExit(f"{method} {path} → HTTP {e.code}: {e.read().decode()[:300]}")


def request(api, method, path, token=None, body=None, headers=None):
    data = json.dumps(body).encode() if body is not None else None
    return response_view(json.loads(raw(api, method, path, token, data, headers=headers) or b"null"))


def upload(api, path, token, filename, content, content_type):
    """multipart/form-data с одной частью file — как отправляет браузер."""
    boundary = uuid.uuid4().hex
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{filename}"\r\n'
            f"Content-Type: {content_type}\r\n\r\n").encode() + content + f"\r\n--{boundary}--\r\n".encode()
    return json.loads(raw(api, "POST", path, token, body, f"multipart/form-data; boundary={boundary}"))


def submit(api, scenario):
    login, product, amount, term, purpose, revenue, profit, payments, extra, _ = scenario
    token = request(api, "POST", "/auth/demo-login", body={"login": login})["accessToken"]
    draft = request(api, "POST", "/client/applications", token,
                    {"productCode": product, "amount": amount, "termMonths": term, "purpose": purpose})
    form = {"finance": {"annualRevenue": revenue, "netProfit": profit, "monthlyLoanPayments": payments},
            "confirmations": {"dataAccurate": True}, **extra}
    request(api, "PATCH", f"/client/applications/{draft['id']}", token, {"bkiConsent": True, "form": form},
            {"If-Match": str(draft["version"])})
    request(api, "POST", f"/client/applications/{draft['id']}/submit", token, headers={"Idempotency-Key": str(uuid.uuid4())})
    return token, draft["id"]


def wait(api, token, app_id, timeout=90):
    started = time.time()
    while True:
        app = request(api, "GET", f"/client/applications/{app_id}", token)
        if app["status"] in FINAL:
            return app, time.time() - started
        if time.time() - started > timeout:
            return app, None
        time.sleep(1)


def run(api, scenario):
    login, expected = scenario[0], scenario[-1]
    token, app_id = submit(api, scenario)
    app, elapsed = wait(api, token, app_id)
    if elapsed is None:
        return False, f"{login}: нет решения за 90 с (статус {app['status']})"
    return app["status"] in expected, line(login, app, elapsed)


def run_documents(api):
    """«Лён»: запрос документов → скан декларации из бухгалтерии → OCR → решение."""
    scenario = next(s for s in SCENARIOS if s[0] == "demo-market")
    token, app_id = submit(api, scenario)
    app, _ = wait(api, token, app_id)
    if app["status"] != "INFO_REQUESTED":
        return False, f"demo-market+док: ожидали запрос документов, статус {app['status']}"
    scan = raw(api, "GET", "/client/demo-documents/USN_DECLARATION?format=png", token)
    started = time.time()
    doc = upload(api, f"/client/applications/{app_id}/documents", token, "declaration-scan.png", scan, "image/png")
    deadline = time.time() + 120
    while doc["status"] in {"UPLOADED", "PROCESSING"} and time.time() < deadline:
        time.sleep(1)
        docs = request(api, "GET", f"/client/applications/{app_id}/documents", token)
        doc = next(d for d in docs if d["id"] == doc["id"])
    if doc["status"] != "RECOGNIZED" or not doc["usedAsEvidence"]:
        return False, f"demo-market+док: скан не подтвердил выручку ({doc['status']}, {doc.get('checks')})"
    request(api, "POST", f"/client/applications/{app_id}/info-response", token, {"answer": ""})
    app, elapsed = wait(api, token, app_id)
    if elapsed is None:
        return False, f"demo-market+док: нет решения после ответа (статус {app['status']})"
    rub = lambda x: f"{x:,.0f} ₽".replace(",", " ")  # noqa: E731
    note = f"OCR {doc['recognitionMs']} мс · доход {rub(doc['revenue'])} → {rub(doc['annualizedRevenue'] or doc['revenue'])} в год"
    return app["status"] in {"APPROVED", "COUNTER_OFFER"}, line("market+скан", app, time.time() - started, note)


def line(login, app, elapsed, note=None):
    detail = app["stage"]["title"]
    if app.get("offer"):
        detail += f" · {app['offer']['amount']:,.0f} ₽ на {app['offer']['termMonths']} мес. под {app['offer']['rate']}%".replace(",", " ")
    if app.get("decision"):
        detail += " · " + "; ".join(app["decision"]["reasons"][:2])
    if app.get("infoRequest") and app["status"] == "INFO_REQUESTED":
        detail += " · " + app["infoRequest"]["question"][:80]
    if note:
        detail = f"{note} · {detail}"
    return f"{login:12} {app['number']} → {app['status']:14} за {elapsed:4.1f} с  {detail}"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--api", default="http://localhost:8080")
    parser.add_argument("--only")
    args = parser.parse_args()
    failed = 0
    checks = [(s[0], lambda s=s: run(args.api, s)) for s in SCENARIOS]
    checks.append(("documents", lambda: run_documents(args.api)))
    for name, check in checks:
        if args.only and name != args.only:
            continue
        ok, text = check()
        print(("  \033[32m✔\033[0m " if ok else "  \033[31m✘\033[0m ") + text)
        failed += 0 if ok else 1
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
