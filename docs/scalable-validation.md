# Проверка раздельной архитектуры

Дата: 28.11.2026. Проверочный Compose-проект: `sigma-architecture`, отдельные БД и volumes; порты 18088 / 13080 / 13081 / 18089. Рабочие данные основного стенда не использовались.

| Проверка | Результат | Как воспроизвести / доказательство |
|---|---|---|
| Полный серверный набор | 443 API + 40 симулятор + 67 форматы ФНС; 550 тестов, без ошибок | `cd backend && LOG_FORMAT=logstash ./gradlew test`; [новые тесты](../backend/api/src/test/kotlin/ru/smartcredit/api/runtime), [журнал внешних операций](../backend/integration-mocks/src/test/kotlin/ru/smartcredit/mocks/OperationJournalTest.kt) |
| Последующие правки удаления и сборка API | Целевые тесты асинхронного контура и восстановления документов прошли | `./gradlew :api:test --tests '*AsyncRuntimeIntegrationTest' --tests '*DocumentRecoveryTest' checkArchitecture :api:bootJar` |
| Циклы и границы модулей | Нарушений нет | `./gradlew checkArchitecture`; `python3 scripts/test_check_architecture.py` — 9 проверок |
| Контракт и оба интерфейса | OpenAPI выгружен из тестового сервера; TypeScript проходит | [OpenAPI](api/openapi.yaml), `make test-frontend` |
| Документация и лицензии | Сайт собран; зависимости проходят проверку разрешённых лицензий | `make docs-build`; `python3 scripts/backend_licenses.py --check` |
| Отдельный процесс миграций | Завершился с кодом 0; API и воркеры запускаются после него | [Compose](../compose.scalable.yml) |
| Одна реплика каждого процесса | Прошли решение → фоновая подпись → выдача; повтор подписи сохранил договор; S3 → OCR → подтверждение выручки | `python3 scripts/scalable_smoke.py --api http://127.0.0.1:18088` |
| Две реплики API, конвейера, OCR и SSE | Все процессы healthy; тот же сквозной сценарий прошёл без дублирования договора | Команда масштабирования из [инструкции](scalable-deployment.md), затем тот же `scalable_smoke.py` |
| Браузерный путь на двух репликах | 1 тест прошёл: клиент → аналитик → фоновая подпись → выдача без перезагрузки (Chromium) | `CLIENT_URL=http://127.0.0.1:13080 BANK_URL=http://127.0.0.1:13081 PLAYWRIGHT_CHANNEL=chromium pnpm exec playwright test tests/credit-flow.spec.ts` из `e2e/`; [тест](../e2e/tests/credit-flow.spec.ts) |
| Просроченная аренда и откат | Старый владелец не подтверждает перехваченную задачу; сбой записи откатывает результат и подтверждение | [BackgroundJobsIntegrationTest](../backend/api/src/test/kotlin/ru/smartcredit/api/runtime/BackgroundJobsIntegrationTest.kt) |
| Публичная изоляция процессов | Gateway и воркеры не обслуживают бизнес-маршруты; чужой статус подписи недоступен | [EventGatewayIsolationTest](../backend/api/src/test/kotlin/ru/smartcredit/api/runtime/EventGatewayIsolationTest.kt), [WorkerIsolationTest](../backend/api/src/test/kotlin/ru/smartcredit/api/runtime/WorkerIsolationTest.kt), [AsyncRuntimeIntegrationTest](../backend/api/src/test/kotlin/ru/smartcredit/api/runtime/AsyncRuntimeIntegrationTest.kt) |

Функциональные прогоны с одной и двумя репликами не являются сравнительным нагрузочным тестом. p95, предельная пропускная способность, масштабирование на четыре реплики, отказ инфраструктуры PostgreSQL/S3 и проверка резервного восстановления здесь не подтверждаются.
