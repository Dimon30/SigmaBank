SHELL := /bin/bash
COMPOSE := docker compose
# Одна версия с packageManager/CI, независимо от глобального pnpm.
PNPM ?= npx -y pnpm@10.34.7
TEST_CONFIG ?= tests/config.json
TEST_ENV_ARGS := $(if $(TEST_ENV),--environment $(TEST_ENV),)

.PHONY: test-resilience test-unit test-api test-load test-up test-history metrics-isolated help up up-ai down reset logs ps stats test test-backend test-frontend lock-backend check e2e collection docs docs-build metrics-up metrics-down metrics-code metrics-benchmark metrics-credentials metrics-import metrics-sync metrics-telegram-setup

help: ## Список команд
	@grep -E '^[a-zA-Z0-9_-]+:.*?## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-16s\033[0m %s\n", $$1, $$2}'

up: ## Собрать и запустить все компоненты
	APP_COMMIT=$$(python3 scripts/metrics/manage.py version) $(COMPOSE) up -d --build
	python3 scripts/metrics/manage.py deployment

up-ai: ## То же + локальная LLM (профиль ai)
	APP_COMMIT=$$(python3 scripts/metrics/manage.py version) $(COMPOSE) --profile ai up -d --build
	python3 scripts/metrics/manage.py deployment

down: ## Остановить
	$(COMPOSE) --profile ai down

reset: ## Остановить и удалить данные (БД, документы) — следующий запуск засеет демо-данные заново
	$(COMPOSE) --profile ai down -v

logs: ## Логи всех сервисов
	$(COMPOSE) logs -f --tail=100

ps: ## Состояние контейнеров и healthchecks
	$(COMPOSE) ps

stats: ## Потребление памяти и CPU
	docker stats --no-stream $$($(COMPOSE) ps -q)

test: ## Все проверки: unit, JVM, типы, API, браузеры, история и нагрузка по конфигурации
	python3 tests/run.py all --config "$(TEST_CONFIG)" $(TEST_ENV_ARGS)

test-unit: ## Unit-тесты Python/Node, включая конфигурацию нагрузки и валидацию контрактов
	python3 tests/run.py unit --config "$(TEST_CONFIG)" $(TEST_ENV_ARGS)

test-api: ## Health, семь сценариев и коллекция с проверкой схем ответов
	python3 tests/run.py api --config "$(TEST_CONFIG)" $(TEST_ENV_ARGS)

test-load: ## Нагрузка: генератор запускается локально или на сервере из tests/config.json
	python3 tests/load/run.py --config "$(TEST_CONFIG)" $(TEST_ENV_ARGS)

test-resilience: ## SSE под нагрузкой, HTTP-перегрузка и границы ИИ на отдельном localhost-стенде
	python3 tests/load/resilience.py

test-up: ## Локальный стенд со source maps для браузерного покрытия
	APP_COMMIT=$$(python3 scripts/metrics/manage.py version) $(COMPOSE) -f docker-compose.yml -f tests/e2e/compose.yml up -d --build --wait --wait-timeout 300

test-history: ## Интеграционные тесты работающего приёмника истории
	python3 tests/run.py history --config "$(TEST_CONFIG)" $(TEST_ENV_ARGS)

test-backend: ## Тесты сервера (нужен Docker для Testcontainers)
	python3 tests/run.py backend --config "$(TEST_CONFIG)" $(TEST_ENV_ARGS)

test-frontend: ## Проверка типов всех приложений и unit-тестов фронтенда
	python3 tests/run.py unit frontend --config "$(TEST_CONFIG)" $(TEST_ENV_ARGS)

lock-backend: ## Обновить lock-файлы Gradle после изменения зависимостей
	cd backend && ./gradlew resolveAndLockAll --write-locks

e2e: ## Браузерные сценарии и V8-покрытие (стенд должен быть запущен)
	python3 tests/run.py e2e --config "$(TEST_CONFIG)" $(TEST_ENV_ARGS)

collection: ## Все запросы коллекции docs/api по запущенному стенду
	python3 tests/api/check_collection.py

docs: ## Сайт документации (Docusaurus) из README и docs/: http://localhost:3002
	cd docs-site && $(PNPM) install --frozen-lockfile && $(PNPM) start

docs-build: ## Собрать сайт документации в docs-site/build (битые ссылки — ошибка)
	cd docs-site && $(PNPM) install --frozen-lockfile && $(PNPM) build

check: ## Smoke-проверка стенда и сквозной прогон шести демо-сценариев через API
	./tests/api/smoke.sh
	python3 tests/api/demo_scenarios.py

metrics-up: ## Панель метрик: http://localhost:3030 (создаёт локальные пароли)
	python3 scripts/metrics/manage.py up

metrics-down: ## Остановить мониторинг, сохранив всю историю
	python3 scripts/metrics/manage.py down

metrics-credentials: ## Показать локальный логин и пароль Grafana
	python3 scripts/metrics/manage.py credentials

metrics-telegram-setup: ## Настроить Telegram-получателя оповещений
	python3 scripts/metrics/manage.py telegram-setup

metrics-code: ## Измерить код, тестовое покрытие и размеры сборок; сохранить в историю
	cd backend && LOG_FORMAT=logstash ./gradlew test codeMetrics --console=plain
	cd frontend && $(PNPM) install --frozen-lockfile && $(PNPM) build && node scripts/code-metrics.mjs
	python3 scripts/metrics/manage.py package

metrics-benchmark: test-load ## Нагрузочный прогон выбранной среды из конфигурации

metrics-isolated: ## Прежний отдельный локальный стенд для сравнения версий с чистой БД
	python3 scripts/metrics/manage.py benchmark

metrics-import: ## Импорт CI-артефакта или каталога: make metrics-import FILE=путь
	python3 scripts/metrics/manage.py import "$(FILE)"

metrics-sync: ## Забрать измерения последних 30 запусков CI через авторизованный GitHub CLI
	python3 scripts/metrics/manage.py sync

SCALABLE_COMPOSE := docker compose -f docker-compose.yml -f compose.scalable.yml
.PHONY: up-scalable down-scalable
up-scalable: ## Раздельные API, воркеры, SSE и S3
	$(SCALABLE_COMPOSE) up -d --build

down-scalable: ## Остановить раздельное развёртывание с сохранением данных
	$(SCALABLE_COMPOSE) down
