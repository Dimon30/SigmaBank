SHELL := /bin/bash
COMPOSE := docker compose
# pnpm из PATH, иначе точная версия через npx (corepack не входит в Node ≥ 25)
PNPM ?= $(shell command -v pnpm >/dev/null 2>&1 && echo pnpm || echo "npx -y pnpm@10.34.7")

.PHONY: help up up-ai down reset logs ps stats test test-backend test-frontend lock-backend check e2e collection docs docs-build

help: ## Список команд
	@grep -E '^[a-zA-Z0-9_-]+:.*?## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-16s\033[0m %s\n", $$1, $$2}'

up: ## Собрать и запустить все компоненты
	$(COMPOSE) up -d --build

up-ai: ## То же + локальная LLM (профиль ai)
	$(COMPOSE) --profile ai up -d --build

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
