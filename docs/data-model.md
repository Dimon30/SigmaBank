# Модель данных

> Статус: проект (Ф0). Схема создаётся миграциями Flyway (`backend/api/src/main/resources/db/migration`) и уточняется по мере реализации; диаграмма обновляется вместе с миграциями.

```mermaid
erDiagram
    COMPANIES ||--o{ USERS : "представители"
    COMPANIES ||--o{ APPLICATIONS : "подаёт"
    PRODUCTS ||--o{ APPLICATIONS : "выбран"
    APPLICATIONS ||--o{ APPLICATION_EVENTS : "журнал"
    APPLICATIONS ||--o{ PROCESS_TASKS : "этапы конвейера"
    APPLICATIONS ||--o{ INTEGRATION_RESULTS : "ответы источников"
    APPLICATIONS ||--o{ DOCUMENTS : "документы"
    APPLICATIONS ||--o{ SCORING_RESULTS : "оценки"
    APPLICATIONS ||--o{ DECISIONS : "решения"
    DECISIONS ||--o| OFFERS : "предложение"
    APPLICATIONS ||--o{ INFO_REQUESTS : "запросы банка"
    APPLICATIONS ||--o| CONTRACTS : "договор и выдача"
    CONTENT_ITEMS ||--o{ FEED_READS : "прочтения"

    COMPANIES {
        uuid id PK
        varchar inn UK
        varchar ogrn
        varchar kind "UL/IP"
        varchar name
        date registered_at
        varchar okved_main
        varchar smb_category
    }
    USERS {
        uuid id PK
        varchar login UK
        varchar password_hash
        varchar role
        uuid company_id FK
    }
    PRODUCTS {
        uuid id PK
        varchar code UK
        varchar name
        numeric min_amount
        numeric max_amount
        int min_term
        int max_term
        numeric base_rate
        jsonb rules
    }
    APPLICATIONS {
        uuid id PK
        varchar number UK
        uuid company_id FK
        uuid product_id FK
        numeric amount
        int term_months
        varchar purpose
        varchar status
        jsonb draft
        bigint version
    }
    APPLICATION_EVENTS {
        bigint id PK
        uuid application_id FK
        varchar type
        varchar from_status
        varchar to_status
        varchar actor_type
        uuid actor_id
        jsonb payload
        timestamptz created_at
    }
    PROCESS_TASKS {
        bigint id PK
        uuid application_id FK
        varchar stage
        varchar state
        int attempts
        timestamptz run_at
        text last_error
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
        varchar file_name
        varchar content_type
        varchar sha256
        varchar storage_key "файл — на volume documents"
        varchar status "RECOGNIZED/UNRECOGNIZED/FAILED"
        varchar method "PDF_TEXT/OCR"
        varchar kind "INCOME_STATEMENT/USN_DECLARATION"
        varchar doc_inn
        int doc_year
        jsonb lines "код строки → рубли"
    }
    SCORING_RESULTS {
        bigint id PK
        uuid application_id FK
        varchar model_version
        int score
        varchar grade
        jsonb factors
    }
    DECISIONS {
        bigint id PK
        uuid application_id FK
        varchar outcome
        varchar decided_by
        varchar policy_version
        jsonb inputs_snapshot
        jsonb reasons
    }
    OFFERS {
        bigint id PK
        bigint decision_id FK
        numeric amount
        int term_months
        numeric rate
        numeric monthly_payment
        varchar state
    }
    INFO_REQUESTS {
        bigint id PK
        uuid application_id FK
        text question
        jsonb required_docs
        text answer
        varchar state
    }
    CONTRACTS {
        uuid id PK
        uuid application_id FK
        varchar number
        timestamptz signed_at
        varchar disbursement_id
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
        uuid user_id
        uuid item_id
        timestamptz read_at
    }
```
