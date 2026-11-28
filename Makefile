SHELL := /bin/bash
COMPOSE := docker compose
# Одна версия с packageManager/CI, независимо от глобального pnpm.
PNPM ?= npx -y pnpm@10.34.7

.PHONY: help up up-ai down reset logs ps stats test test-backend test-frontend lock-backend check e2e collection docs docs-build metrics-up metrics-down metrics-code metrics-benchmark metrics-credentials metrics-import metrics-sync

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

test: test-backend test-frontend ## Все автотесты

test-backend: ## Тесты сервера (нужен Docker для Testcontainers)
	cd backend && ./gradlew test

test-frontend: ## Проверка типов и лицензий фронтенда
	cd frontend && $(PNPM) install --frozen-lockfile && $(PNPM) typecheck && $(PNPM) licenses list --prod --json | node scripts/check-licenses.mjs

lock-backend: ## Обновить lock-файлы Gradle после изменения зависимостей
	cd backend && ./gradlew resolveAndLockAll --write-locks

e2e: ## Сквозной тест в браузере (установленный Google Chrome; стенд должен быть запущен)
	cd e2e && PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1 $(PNPM) install --frozen-lockfile && $(PNPM) exec playwright test

collection: ## Все запросы коллекции docs/api по запущенному стенду
	python3 scripts/check_collection.py

docs: ## Сайт документации (Docusaurus) из README и docs/: http://localhost:3002
	cd docs-site && $(PNPM) install --frozen-lockfile && $(PNPM) start

docs-build: ## Собрать сайт документации в docs-site/build (битые ссылки — ошибка)
	cd docs-site && $(PNPM) install --frozen-lockfile && $(PNPM) build

check: ## Smoke-проверка стенда и сквозной прогон шести демо-сценариев через API
	./scripts/smoke.sh
	python3 scripts/demo_scenarios.py

metrics-up: ## Панель метрик: http://localhost:3030 (создаёт локальные пароли)
	python3 scripts/metrics/manage.py up

metrics-down: ## Остановить мониторинг, сохранив всю историю
	python3 scripts/metrics/manage.py down

metrics-credentials: ## Показать локальный логин и пароль Grafana
	python3 scripts/metrics/manage.py credentials

metrics-code: ## Измерить код, тестовое покрытие и размеры сборок; сохранить в историю
	cd backend && LOG_FORMAT=logstash ./gradlew test codeMetrics --console=plain
	cd frontend && $(PNPM) install --frozen-lockfile && $(PNPM) build && node scripts/code-metrics.mjs
	python3 scripts/metrics/manage.py package

metrics-benchmark: ## Изолированный стенд: 3 повтора с чистой БД и прогревом, затем браузеры
	cd e2e && PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1 $(PNPM) install --frozen-lockfile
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
