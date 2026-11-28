# Модель данных

Схема соответствует миграциям Flyway V1–V11 в `backend/api/src/main/resources/db/migration`. Диаграмма показывает основные поля и связи; полный DDL, ограничения и индексы находятся в миграциях.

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
        text file_name
        text content_type
        text sha256
        text storage_key "ключ файла в настроенном хранилище"
        text status "UPLOADED/PROCESSING/RECOGNIZED/UNRECOGNIZED/FAILED"
        text method "PDF_TEXT/OCR"
        text kind "INCOME_STATEMENT/USN_DECLARATION"
        text doc_inn
        int doc_year
        jsonb lines "код строки → рубли"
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

## Хранение и ограничения

- `applications.form` хранит данные мастера, `version` используется для оптимистичной блокировки. Заявитель и назначенный сотрудник — разные связи с `users`.
- `application_events` — журнал только для добавления: триггер запрещает изменение и удаление событий. Из него строятся история заявки и SSE-обновления.
- `process_tasks` — транзакционная очередь конвейера. Воркеры забирают готовые задачи через `FOR UPDATE SKIP LOCKED`; попытки, блокировка и ошибка сохраняются в БД.
- Для пары `(application_id, source)` в `integration_results` разрешён один результат. Снимок входов скоринга находится в `scoring_results.inputs`, версия политики и метрики решения — в `decisions`.
- На заявку приходится не более одного договора (`contracts.application_id` уникален). Условия договора связаны с принятым предложением через `offer_id`.
- В базовом режиме файлы документов лежат на volume `documents`, в раздельном — в S3-совместимом хранилище. В БД находятся метаданные, ключ, хеш, распознанные показатели и связь с пользователем. `document_file_tasks` хранит задачи очистки файлов после сбоев.
- `background_jobs` хранит фоновые задания с ключом дедупликации, арендой и результатом; в раздельном режиме они используются для обработки документов, подписи и помощника. `process_tasks.lease_token` защищает подтверждение задачи владельцем аренды.
- `product_events` хранит события продуктовой аналитики с привязкой к пользователю, компании и, при наличии, заявке.
- В `idempotency_keys` составной ключ `(user_id, key)`; `user_id` логически связан с пользователем, но внешнего ключа в DDL нет.
- Email пользователя уникален без учёта регистра для значений, отличных от NULL (`users_email_idx`). Телефон, email и дата согласия добавлены миграцией V8.
- `content_items` и `feed_reads` обслуживают API ленты, которая не отображается в текущем кабинете. `feed_reads.item_key` — строковый ключ материала, события или следующего шага, поэтому внешнего ключа на `content_items` нет. Первичный ключ — `(user_id, item_key)`.
