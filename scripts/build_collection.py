#!/usr/bin/env python3
"""Собирает коллекцию запросов docs/api/SigmaBank.postman_collection.json (формат Postman v2.1).

Коллекцию открывают Bruno (open source, без учётной записи), Postman и Hoppscotch. Переменные
(токены, id заявки, версия) сохраняются тестовыми скриптами вида
pm.collectionVariables.set('name', pm.response.json().path) — тот же шаблон понимает
tests/api/check_collection.py, который прогоняет коллекцию по стенду без сторонних инструментов.
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent


def save(*pairs):
    return [{"listen": "test", "script": {"type": "text/javascript", "exec": [
        f"pm.collectionVariables.set('{name}', pm.response.json(){path});" for name, path in pairs
    ] + ["pm.test('2xx', () => pm.expect(pm.response.code).to.be.below(300));"]}}]


def req(name, method, path, token=None, body=None, headers=None, events=None, description=None, base="baseUrl", formdata=None):
    h = [{"key": "Content-Type", "value": "application/json"}] if body is not None else []
    if token:
        h.append({"key": "Authorization", "value": f"Bearer {{{{{token}}}}}"})
    for k, v in (headers or {}).items():
        h.append({"key": k, "value": v})
    raw_url = "{{" + base + "}}" + path
    request = {"method": method, "header": h, "url": {"raw": raw_url}}
    if body is not None:
        request["body"] = {"mode": "raw", "raw": json.dumps(body, ensure_ascii=False, indent=2), "options": {"raw": {"language": "json"}}}
    if formdata is not None:
        request["body"] = {"mode": "formdata", "formdata": formdata}
    if description:
        request["description"] = description
    item = {"name": name, "request": request}
    if events:
        item["event"] = events
    return item


def folder(name, items, description=None):
    f = {"name": name, "item": items}
    if description:
        f["description"] = description
    return f


def registration_formdata():
    request = {
        "inn": "{{registrationInn}}", "lastName": "Лебедев", "firstName": "Николай", "middleName": "Петрович",
        "position": "Генеральный директор", "phone": "+7 (912) 345-67-89", "email": "n.lebedev@example.com",
        "login": "n.lebedev", "password": "Servis2026", "personalDataConsent": True, "authorityConfirmed": True,
    }
    return [
        {"key": "request", "contentType": "application/json", "type": "text", "value": json.dumps(request, ensure_ascii=False, indent=2)},
        {"key": "passportSpread", "type": "file", "src": "tests/api/fixtures/passport-sample.png"},
    ]


collection = {
    "info": {
        "_postman_id": "6f2b9c1e-5a7d-4c1b-9f3e-2d8a7b6c5e41",
        "name": "SigmaBank — умный кредитный кабинет",
        "description": (
            "Сквозной сценарий API: вход, подача заявки, документы, решение банка, оформление, дашборд.\n\n"
            "Стенд: `docker compose up -d --build`. Запросы выполняются по порядку — переменные коллекции "
            "(токены, id заявки, версия) заполняются сами. Все данные выдуманные, внешние системы смоделированы "
            "в контейнере integration-mocks. Спецификация: docs/api/openapi.yaml, Swagger UI: http://localhost:8080/swagger-ui.html"
        ),
        "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json",
    },
    "variable": [
        {"key": "baseUrl", "value": "http://localhost:8080/api/v1"},
        {"key": "mocksUrl", "value": "http://localhost:8090"},
        {"key": "clientLogin", "value": "demo-coffee"},
        {"key": "marketToken", "value": ""},
        {"key": "clientToken", "value": ""},
        {"key": "analystToken", "value": ""},
        {"key": "headToken", "value": ""},
        {"key": "applicationId", "value": ""},
        {"key": "version", "value": ""},
        {"key": "marketApplicationId", "value": ""},
        {"key": "marketVersion", "value": ""},
        {"key": "metalApplicationId", "value": ""},
        {"key": "metalVersion", "value": ""},
        {"key": "registrationInn", "value": "0199300124"},
    ],
    "item": [
        folder("0. Система", [
            req("Версия сервера и схемы БД", "GET", "/system/info"),
        ]),
        folder("1. Вход", [
            req("Демо-панель: персоны и сотрудники", "GET", "/auth/demo-accounts"),
            req("Вход клиента (кофейня)", "POST", "/auth/demo-login", body={"login": "{{clientLogin}}"},
                events=save(("clientToken", ".accessToken"))),
            req("Вход клиента (магазин без подтверждённой выручки)", "POST", "/auth/demo-login", body={"login": "demo-market"},
                events=save(("marketToken", ".accessToken"))),
            req("Вход analytics", "POST", "/auth/demo-login", body={"login": "analyst"},
                events=save(("analystToken", ".accessToken"))),
            req("Вход руководителя", "POST", "/auth/demo-login", body={"login": "head"},
                events=save(("headToken", ".accessToken"))),
            req("Вход по логину и паролю", "POST", "/auth/login", body={"login": "demo-metal", "password": "demo1234"}),
            req("Текущий пользователь", "GET", "/auth/me", token="clientToken"),
        ]),
        folder("2. Регистрация компании", [
            req("Компания по ИНН из ЕГРЮЛ/ЕГРИП", "GET", "/auth/registration/company?inn={{registrationInn}}",
                description="Сведения выдаёт симулятор реестра. Для повторного прогона укажите другой ИНН с верной контрольной суммой."),
            req("Регистрация представителя", "POST", "/auth/register", formdata=registration_formdata(),
                description="Заявка отправляется multipart/form-data: JSON-поле request и одно фото разворота паспорта со страницами 2 и 3 в поле passportSpread. "
                            "В коллекции используется синтетическое изображение. После отправки требуется решение сотрудника банка; повторный запрос для уже подключённой компании вернёт 409 COMPANY_ALREADY_REGISTERED."),
        ]),
        folder("3. Клиент: от подбора до выдачи (кофейня)", [
            req("Каталог продуктов", "GET", "/products"),
            req("Ограничения запроса и сроки кредита", "GET", "/products/input-options"),
            req("Подбор продукта под задачу", "POST", "/products/recommendations", token="clientToken",
                body={"purpose": "WORKING_CAPITAL", "amount": 1500000, "termMonths": 24}),
            req("Калькулятор платежа", "POST", "/products/EXPRESS/calculation", body={"amount": 1500000, "termMonths": 24}),
            req("Сведения о компании", "GET", "/client/company", token="clientToken"),
            req("Создать черновик", "POST", "/client/applications", token="clientToken",
                body={"productCode": "EXPRESS", "amount": 1500000, "termMonths": 24, "purpose": "WORKING_CAPITAL"},
                events=save(("applicationId", ".details.identity.id"), ("version", ".details.lifecycle.version"))),
            req("Автосохранение черновика", "PATCH", "/client/applications/{{applicationId}}", token="clientToken",
                headers={"If-Match": "{{version}}"},
                body={"bkiConsent": True, "form": {"finance": {"annualRevenue": 9600000, "netProfit": 1450000, "monthlyLoanPayments": 38000},
                                                  "confirmations": {"dataAccurate": True}}},
                events=save(("version", ".details.lifecycle.version"))),
            req("Отправить заявку в банк", "POST", "/client/applications/{{applicationId}}/submit", token="clientToken",
                headers={"Idempotency-Key": "{{$guid}}"}),
            req("Статус заявки (повторять до решения ~10 с)", "GET", "/client/applications/{{applicationId}}", token="clientToken"),
            req("Принять предложение", "POST", "/client/applications/{{applicationId}}/offer/accept", token="clientToken",
                headers={"Idempotency-Key": "{{$guid}}"}),
            req("Подписать договор (ПЭП, пароль от кабинета)", "POST", "/client/applications/{{applicationId}}/sign", token="clientToken",
                headers={"Idempotency-Key": "{{$guid}}"}, body={"password": "demo1234"}),
            req("Персональная лента", "GET", "/client/feed", token="clientToken"),
        ]),
        folder("4. Документы (магазин)", [
            req("Черновик на 5 млн", "POST", "/client/applications", token="marketToken",
                body={"productCode": "EXPRESS", "amount": 5000000, "termMonths": 24, "purpose": "WORKING_CAPITAL"},
                events=save(("marketApplicationId", ".details.identity.id"), ("marketVersion", ".details.lifecycle.version"))),
            req("Данные заявки", "PATCH", "/client/applications/{{marketApplicationId}}", token="marketToken",
                headers={"If-Match": "{{marketVersion}}"},
                body={"bkiConsent": True, "form": {"finance": {"annualRevenue": 14000000, "netProfit": 1200000, "monthlyLoanPayments": 0},
                                                  "confirmations": {"dataAccurate": True}}}),
            req("Отправить — ждём запрос документов", "POST", "/client/applications/{{marketApplicationId}}/submit", token="marketToken",
                headers={"Idempotency-Key": "{{$guid}}"}),
            req("Статус: ждём «Нужны данные» (~10 с)", "GET", "/client/applications/{{marketApplicationId}}", token="marketToken"),
            req("Документы в бухгалтерии клиента", "GET", "/client/demo-documents", token="marketToken"),
            req("Скачать скан декларации по УСН", "GET", "/client/demo-documents/USN_DECLARATION?format=png", token="marketToken",
                description="Сохраните ответ в файл и приложите его следующим запросом."),
            req("Приложить документ (multipart, поле file)", "POST", "/client/applications/{{marketApplicationId}}/documents",
                token="marketToken", formdata=[{"key": "file", "type": "file", "src": ""}],
                description="Выберите сохранённый файл. Документ распознаётся сразу: в ответе — показатели и сверка."),
            req("Ответить на запрос документами", "POST", "/client/applications/{{marketApplicationId}}/info-response",
                token="marketToken", body={"answer": ""}),
            req("Решение после документов", "GET", "/client/applications/{{marketApplicationId}}", token="marketToken"),
        ]),
        folder("5. Банк", [
            req("Заявка металлообработки на 20 млн (уйдёт специалисту)", "POST", "/client/applications", token="metalToken",
                body={"productCode": "INVESTMENT", "amount": 20000000, "termMonths": 60, "purpose": "EQUIPMENT"},
                events=save(("metalApplicationId", ".details.identity.id"), ("metalVersion", ".details.lifecycle.version"))),
            req("Данные заявки и залог", "PATCH", "/client/applications/{{metalApplicationId}}", token="metalToken",
                headers={"If-Match": "{{metalVersion}}"},
                body={"bkiConsent": True, "form": {"finance": {"annualRevenue": 86400000, "netProfit": 7400000, "monthlyLoanPayments": 405000},
                                                  "collateral": {"type": "EQUIPMENT", "value": 22000000, "description": "Обрабатывающий центр"},
                                                  "confirmations": {"dataAccurate": True}}}),
            req("Отправить заявку", "POST", "/client/applications/{{metalApplicationId}}/submit", token="metalToken",
                headers={"Idempotency-Key": "{{$guid}}"}),
            req("Статус: ждём рассмотрения специалистом (~10 с)", "GET", "/client/applications/{{metalApplicationId}}", token="metalToken"),
            req("Очередь: ждут решения", "GET", "/bank/applications?group=REVIEW", token="headToken"),
            req("Взять в работу", "POST", "/bank/applications/{{metalApplicationId}}/assign", token="analystToken"),
            req("Досье", "GET", "/bank/applications/{{metalApplicationId}}", token="analystToken"),
            req("Решение специалиста", "POST", "/bank/applications/{{metalApplicationId}}/decision", token="analystToken",
                headers={"Idempotency-Key": "{{$guid}}"},
                body={"outcome": "APPROVED", "clientMessage": "Кредит одобрен: залог покрывает сумму, нагрузка комфортная",
                      "comment": "Проверил залог"}),
            req("Клиент видит решение", "GET", "/client/applications/{{metalApplicationId}}", token="metalToken"),
            req("Дашборд за 30 дней", "GET", "/bank/dashboard?days=30", token="headToken"),
        ]),
        folder("6. Симулятор внешних систем", [
            req("Выписка ЕГРЮЛ (XML по формату ФНС)", "GET", "/egrul/v1/extract?inn=0199100220", base="mocksUrl"),
            req("«Прозрачный бизнес»", "GET", "/pb/v1/taxpayer?inn=0199100220", base="mocksUrl"),
            req("Включить сбой БКИ", "PUT", "/admin/v1/faults", base="mocksUrl", body={"source": "BKI", "mode": "ERROR"},
                description="Заявки будут уходить специалисту после трёх попыток. Можно ограничить одним клиентом: поле inn. "
                            "Выключить — тот же запрос с mode NONE или DELETE /admin/v1/faults."),
            req("Включённые сбои", "GET", "/admin/v1/faults", base="mocksUrl"),
            req("Выключить все сбои", "DELETE", "/admin/v1/faults", base="mocksUrl"),
        ]),
    ],
}

# Вход металлообработки — в папку «Вход», переменная metalToken
collection["variable"].append({"key": "metalToken", "value": ""})
collection["item"][1]["item"].insert(3, req("Вход клиента (металлообработка)", "POST", "/auth/demo-login", body={"login": "demo-metal"},
                                            events=save(("metalToken", ".accessToken"))))

def main():
    out = ROOT / "docs" / "api" / "SigmaBank.postman_collection.json"
    out.write_text(json.dumps(collection, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"{out.relative_to(ROOT)}: {sum(len(f['item']) for f in collection['item'])} запросов")


if __name__ == "__main__":
    main()
