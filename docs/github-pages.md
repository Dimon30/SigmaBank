# Публикация клиентского кабинета на GitHub Pages

GitHub Pages — опциональная публикация статической сборки `frontend/client-web`. Рабочие адреса клиента, представителя банка, агента, магазина и документации собраны в [README](../README.md). Для размещения всех сервисов вместе используйте [инструкцию по развёртыванию на сервере](server-deployment.md).

Когда задано `PAGES_ENABLED=true`, workflow проверяет типы, собирает клиент и публикует его при каждом push в `main`. Запуск вручную доступен в Actions → Deploy client to GitHub Pages → Run workflow (ветка `main`). [Конфигурация публикации](../.github/workflows/pages.yml)

## Однократная настройка репозитория

1. В Settings → Pages → Build and deployment выберите Source: **GitHub Actions**.
2. Если для окружения `github-pages` заданы ограничения, разрешите deployment из `main`.
3. Добавьте в Settings → Secrets and variables → Actions → Variables переменную `PAGES_ENABLED` со значением `true`.
4. Добавьте там же `PAGES_API_ORIGIN` с публичным HTTPS origin сервера, например `https://api.example.org` — без `/api/v1`, логина, пароля или query-параметров. Это публичная настройка сборки, не секрет.
5. Запустите workflow вручную или выполните push в `main`. Адрес сайта появится в окружении `github-pages` и в отчёте workflow.

Без `PAGES_API_ORIGIN` интерфейс публикуется, но вход отключён и показано сообщение о неподключённом сервере. Локальный API на `localhost:8080` недоступен посетителям опубликованного сайта.

## Сервер API

GitHub Pages размещает только статические файлы. API, PostgreSQL, документы и интеграции должны работать на отдельном сервере. Workflow не разворачивает их и не переносит данные локального стенда.

На API или его reverse proxy разрешите CORS для точного origin Pages (например, `https://dimon30.github.io`, без `/SigmaBank/`). Нужны методы GET, POST, PUT, PATCH, DELETE, OPTIONS и заголовки Authorization, Content-Type, If-Match, Idempotency-Key, Last-Event-ID. Клиент сохраняет профиль пользователя и компании методом PUT. Для скачивания файлов с исходным именем откройте заголовок Content-Disposition. Поток `/api/v1/events/stream` должен поддерживать SSE без буферизации прокси. Токен передаётся в Authorization, в URL не добавляется.

## Адреса и локальный запуск

Workflow берёт базовый путь из `actions/configure-pages`, поэтому ассеты работают и в `/SigmaBank/`, и на собственном домене. Pages использует hash-маршруты: `/SigmaBank/#/login`, `/SigmaBank/#/applications/…`; прямой переход и обновление не требуют серверного SPA fallback.

Локально `make up` открывает [клиентский кабинет в Docker](http://localhost:3000/login). Для разработки с Vite запустите `pnpm dev:client` из `frontend` и откройте [клиент в режиме разработки](http://localhost:5173/login). Обе версии используют обычные маршруты `/login` и `/applications/…` и отправляют запросы на `/api/v1`.
