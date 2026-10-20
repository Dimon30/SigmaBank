#!/usr/bin/env python3
"""Сквозная проверка шести демо-сценариев через API (только стандартная библиотека Python).

Для каждой демо-персоны: вход → черновик → данные заявки → отправка → ожидание решения конвейера.
Использование: python3 scripts/demo_scenarios.py [--api http://localhost:8080] [--only demo-coffee]
"""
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


def request(api, method, path, token=None, body=None, headers=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(f"{api}/api/v1{path}", data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return json.loads(r.read() or b"null")
    except urllib.error.HTTPError as e:
        raise SystemExit(f"{method} {path} → HTTP {e.code}: {e.read().decode()[:300]}")


def run(api, scenario):
    login, product, amount, term, purpose, revenue, profit, payments, extra, expected = scenario
    token = request(api, "POST", "/auth/demo-login", body={"login": login})["accessToken"]
    draft = request(api, "POST", "/client/applications", token,
                    {"productCode": product, "amount": amount, "termMonths": term, "purpose": purpose})
    form = {"finance": {"annualRevenue": revenue, "netProfit": profit, "monthlyLoanPayments": payments},
            "confirmations": {"dataAccurate": True}, **extra}
    request(api, "PATCH", f"/client/applications/{draft['id']}", token, {"bkiConsent": True, "form": form},
            {"If-Match": str(draft["version"])})
    request(api, "POST", f"/client/applications/{draft['id']}/submit", token, headers={"Idempotency-Key": str(uuid.uuid4())})
    started = time.time()
    while True:
        app = request(api, "GET", f"/client/applications/{draft['id']}", token)
        if app["status"] in FINAL:
            break
        if time.time() - started > 90:
            return False, f"{login}: нет решения за 90 с (статус {app['status']})"
        time.sleep(1)
    elapsed = time.time() - started
    ok = app["status"] in expected
    detail = app["stage"]["title"]
    if app.get("offer"):
        detail += f" · {app['offer']['amount']:,.0f} ₽ на {app['offer']['termMonths']} мес. под {app['offer']['rate']}%".replace(",", " ")
    if app.get("decision"):
        detail += " · " + "; ".join(app["decision"]["reasons"][:2])
    if app.get("infoRequest"):
        detail += " · " + app["infoRequest"]["question"][:80]
    return ok, f"{login:12} {app['number']} → {app['status']:14} за {elapsed:4.1f} с  {detail}"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--api", default="http://localhost:8080")
    parser.add_argument("--only")
    args = parser.parse_args()
    failed = 0
    for scenario in SCENARIOS:
        if args.only and scenario[0] != args.only:
            continue
        ok, line = run(args.api, scenario)
        print(("  \033[32m✔\033[0m " if ok else "  \033[31m✘\033[0m ") + line)
        failed += 0 if ok else 1
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
