# Модель данных

Диаграмма показывает ядро кредитной заявки. Регистрация, полномочия, продажи и доступ к документам описаны ниже. Текущая схема включает миграции Flyway по V43 включительно. [DDL и индексы PostgreSQL](../backend/api/src/main/resources/db/migration)

```mermaid
erDiagram
    COMPANIES |o--o{ USERS : "представители"
    COMPANIES ||--o{ APPLICATIONS : "подаёт"
    USERS ||--o{ APPLICATIONS : "заявитель"
    USERS |o--o{ APPLICATIONS : "ответственный сотрудник"
    PRODUCTS |o--o{ APPLICATIONS : "выбран"
    COMPANIES ||--o{ APPLICATION_EVENTS : "события компании"
    COMPANIES ||--o{ DOCUMENTS : "документы компании"
    APPLICATIONS ||--o{ APPLICATION_EVENTS : "журнал"
    APPLICATIONS ||--o{ PROCESS_TASKS : "этапы конвейера"
    APPLICATIONS ||--o{ INTEGRATION_RESULTS : "ответы источников"
    APPLICATIONS ||--o{ DOCUMENTS : "документы"
    APPLICATIONS ||--o{ SCORING_RESULTS : "оценки"
    APPLICATIONS ||--o{ DECISIONS : "решения"
    SCORING_RESULTS |o--o{ DECISIONS : "основание"
    USERS |o--o{ DECISIONS : "решение сотрудника"
    DECISIONS ||--o{ OFFERS : "предложения"
    APPLICATIONS ||--o{ OFFERS : "условия"
    PRODUCTS ||--o{ OFFERS : "продукт"
    USERS |o--o{ INFO_REQUESTS : "запрос сотрудника"
    APPLICATIONS ||--o{ INFO_REQUESTS : "запросы банка"
    APPLICATIONS ||--o| CONTRACTS : "договор и выдача"
    OFFERS ||--o{ CONTRACTS : "принятые условия"
    USERS ||--o{ DOCUMENTS : "загрузил"
    USERS ||--o{ FEED_READS : "прочтения"

    APP_META {
        varchar key PK
        text value
        timestamptz updated_at
    }
    COMPANIES {
        uuid id PK
        varchar inn UK
        varchar ogrn
        varchar kind "UL/IP"
        text full_name
        text short_name
        varchar brand
        date registered_at
        varchar okved_main
    }
    USERS {
        uuid id PK
        varchar login UK
        varchar password_hash
        varchar role
        varchar full_name
        uuid company_id FK
        varchar phone
        varchar email UK
        timestamptz pd_consent_at
    }
    PRODUCTS {
        uuid id PK
        varchar code UK
        varchar name
        numeric min_amount
        numeric max_amount
        int min_term_months
        int max_term_months
        numeric base_rate
        varchar collateral
        numeric auto_decision_limit
        numeric documents_threshold
        jsonb required_documents
    }
    APPLICATIONS {
        uuid id PK
        varchar number UK
        uuid company_id FK
        uuid applicant_id FK
        uuid assignee_id FK
        uuid product_id FK
        numeric amount
        int term_months
        varchar purpose
        varchar status
        jsonb form
        timestamptz bki_consent_at
        bigint version
    }
    APPLICATION_EVENTS {
        bigint id PK
        uuid application_id FK
        uuid company_id FK
        varchar type
        varchar from_status
        varchar to_status
        varchar actor_type
        uuid actor_id
        jsonb payload
        timestamptz created_at
    }
    IDEMPOTENCY_KEYS {
        uuid user_id PK
        varchar key PK
        varchar operation
        int response_status
        jsonb response_body
        timestamptz created_at
    }
    PROCESS_TASKS {
        bigint id PK
        uuid application_id FK
        varchar stage
        varchar state
        int attempts
        timestamptz run_at
        varchar locked_by
        timestamptz locked_at
        uuid lease_token
        text last_error
    }
    BACKGROUND_JOBS {
        uuid id PK
        text kind
        text dedupe_key UK
        jsonb payload
        text result
        text state
        int attempts
        timestamptz run_at
        uuid lease_token
        timestamptz lease_until
    }
    DOCUMENT_FILE_TASKS {
        text storage_key PK
        text kind
        int attempts
        timestamptz available_at
    }
    PRODUCT_EVENTS {
        bigint id PK
        uuid user_id FK
        uuid company_id FK
        uuid application_id FK
        varchar event_type
        varchar step
        timestamptz created_at
    }
    INTEGRATION_RESULTS {
        bigint id PK
        uuid application_id FK
        varchar source
        varchar status
        jsonb payload
        int latency_ms
    }
    DOCUMENTS {
        uuid id PK
        uuid application_id FK
        uuid company_id FK
        uuid uploaded_by FK
        text content_type
        bigint size_bytes
        text storage_key "ключ файла в настроенном хранилище"
        text status "UPLOADED/PROCESSING/RECOGNIZED/UNRECOGNIZED/FAILED"
        bytea wrapped_file_key "защищённый ключ документа"
        bytea encrypted_metadata "имя, SHA-256 и результаты распознавания"
    }
    SCORING_RESULTS {
        bigint id PK
        uuid application_id FK
        varchar model_version
        int score
        varchar grade
        numeric pd
        jsonb factors
        jsonb inputs
    }
    DECISIONS {
        bigint id PK
        uuid application_id FK
        varchar outcome
        varchar decided_by
        uuid employee_id FK
        bigint scoring_id FK
        varchar policy_version
        varchar recommendation
        jsonb reasons
        text client_message
        jsonb metrics
    }
    OFFERS {
        bigint id PK
        uuid application_id FK
        bigint decision_id FK
        uuid product_id FK
        numeric amount
        int term_months
        numeric rate
        numeric monthly_payment
        varchar state
    }
    INFO_REQUESTS {
        bigint id PK
        uuid application_id FK
        uuid employee_id FK
        varchar requested_by
        varchar reason_code
        text question
        jsonb required_documents
        text answer
        varchar state
    }
    CONTRACTS {
        uuid id PK
        uuid application_id FK,UK
        bigint offer_id FK
        varchar number UK
        varchar document_hash
        varchar signature_id
        timestamptz signed_at
        varchar disbursement_id
        varchar loan_account
        varchar settlement_account
        timestamptz disbursed_at
        jsonb schedule
    }
    CONTENT_ITEMS {
        uuid id PK
        varchar kind
        varchar title
        text body
        jsonb targeting
        int priority
    }
    FEED_READS {
        uuid user_id PK,FK
        varchar item_key PK
        timestamptz read_at
    }
```

## Регистрация и полномочия

| Таблица | Что хранит |
|---|---|
| `registration_requests` | Заявление на регистрацию, хеш токена для просмотра статуса, решение сотрудника. Пока статус `PENDING`, заявление и фото разворота паспорта хранятся зашифрованными. Разворот находится в `passport_page_2`. У старых заявлений возможен второй снимок в `passport_page_3`. При решении зашифрованные данные и их ключи очищаются. |
| `companies` | Кроме реестровых реквизитов, профиль включает отображаемое название, контактный телефон, email, сайт, фактический адрес и описание. |
| `company_authorities` | Одна проверка на пару «представитель — компания». При создании клиента триггер открывает проверку. Назначенный руководитель подтверждает или отзывает полномочия, версия защищает от конкурирующих решений. |
| `company_authority_decisions` | История решений по полномочиям. Пара `(authority_id, version)` уникальна. |

## Агентские продажи и заказы

| Таблица | Что хранит |
|---|---|
| `sales_agent_profiles` | Участие пользователя с ролью `SALES_AGENT` во внешней или внутренней программе. |
| `in_person_drafts` | Заказ агента для компании по ИНН. Новая форма записывает предмет покупки, цену и собственные средства. Сумма кредита равна их разнице. У прежних записей сохранена дата сверки паспорта. Пара `(agent_id, request_key)` защищает от повторной записи. |
| `sales_referrals` | Агент, тариф и связь с принятой заявкой. При очном оформлении связь записывается при принятии заказа представителем, у неё тот же ID, что и у очной записи. Для заказов по ссылке хранится хеш токена. |
| `sales_orders` | Коммерческий заказ, связанный с привлечением через первичный ключ `referral_id`. Содержит продавца, состав, сумму, собственные средства и дату подтверждения оплаты. |
| `sales_referral_rewards` | Начисление по подписанному договору. Уникальность привлечения, заявки и договора защищает от повторного начисления. |

Функция `client_application_visible` ограничивает видимость личной копии очного заказа. Среди пользователей компании её видит принявший заказ представитель с действующими подтверждёнными полномочиями. [Сценарии агентских продаж](sales-referrals.md)

## Хранение и ограничения

- `applications.form` хранит данные мастера, `version` используется для оптимистичной блокировки. Заявитель и назначенный сотрудник — разные связи с `users`.
- `application_events` — журнал только для добавления: триггер запрещает изменение и удаление событий. Из него строятся история заявки и SSE-обновления.
- `process_tasks` — транзакционная очередь конвейера. Воркеры забирают готовые задачи через `FOR UPDATE SKIP LOCKED`; попытки, блокировка и ошибка сохраняются в БД.
- Для пары `(application_id, source)` в `integration_results` разрешён один результат. Снимок входов скоринга находится в `scoring_results.inputs`, версия политики и метрики решения — в `decisions`.
- На заявку приходится не более одного договора (`contracts.application_id` уникален). Условия договора связаны с принятым предложением через `offer_id`.
- Зашифрованные оригиналы документов лежат на volume `documents` в базовом режиме и в S3-совместимом хранилище в раздельном. В PostgreSQL отдельно хранятся технические поля, защищённый ключ файла и зашифрованные метаданные. `document_file_tasks` хранит задачи очистки файлов после сбоев.
- `head_company_portfolio` связывает руководителя с компаниями его портфеля. Разрешения на чтение оригиналов хранятся отдельно в `application_document_grants` для назначенного аналитика и в `company_document_grants` для руководителя. `document_read_audit` фиксирует результат попытки чтения. [Хранение документов и права доступа](document-storage-access.md)
- `router_ai_budget_days` и `router_ai_reservations` учитывают дневной бюджет RouterAI и стоимость отдельных вызовов при использовании этого провайдера.
- `background_jobs` хранит фоновые задания с ключом дедупликации, арендой и результатом; в раздельном режиме они используются для обработки документов, подписи и помощника. `process_tasks.lease_token` защищает подтверждение задачи владельцем аренды.
- `product_events` хранит события продуктовой аналитики с привязкой к пользователю, компании и, при наличии, заявке.
- В `idempotency_keys` составной ключ `(user_id, key)`; `user_id` логически связан с пользователем, но внешнего ключа в DDL нет.
- Email пользователя уникален без учёта регистра для значений, отличных от NULL (`users_email_idx`). Телефон, email и дата согласия добавлены миграцией V8.
- `content_items` и `feed_reads` обслуживают API ленты, которая не отображается в текущем кабинете. `feed_reads.item_key` — строковый ключ материала, события или следующего шага, поэтому внешнего ключа на `content_items` нет. Первичный ключ — `(user_id, item_key)`.
