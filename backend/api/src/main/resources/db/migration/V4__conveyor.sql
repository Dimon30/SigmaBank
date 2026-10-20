-- Кредитный конвейер: очередь задач, результаты интеграций, скоринг, решения, предложения, запросы информации.

-- Очередь задач конвейера (transactional outbox): задача создаётся в одной транзакции со сменой статуса.
-- Воркеры забирают задачи через SELECT ... FOR UPDATE SKIP LOCKED.
create table process_tasks (
    id             bigserial primary key,
    application_id uuid        not null references applications (id),
    stage          varchar(16) not null check (stage in ('CHECK', 'ENRICH', 'ASSESS', 'DISBURSE')),
    state          varchar(16) not null default 'PENDING' check (state in ('PENDING', 'RUNNING', 'DONE', 'FAILED')),
    attempts       int         not null default 0,
    run_at         timestamptz not null default now(),
    locked_by      varchar(64),
    locked_at      timestamptz,
    last_error     text,
    created_at     timestamptz not null default now(),
    updated_at     timestamptz not null default now()
);

create index process_tasks_due_idx on process_tasks (run_at) where state = 'PENDING';
create index process_tasks_app_idx on process_tasks (application_id, id);

-- Ответы внешних источников по заявке (нормализованные). Повторная обработка заявки использует сохранённое.
create table integration_results (
    id             bigserial primary key,
    application_id uuid        not null references applications (id),
    source         varchar(16) not null check (source in ('EGRUL', 'PB', 'GIRBO', 'BKI', 'ABS')),
    status         varchar(16) not null check (status in ('OK', 'NOT_FOUND', 'UNAVAILABLE')),
    payload        jsonb,
    latency_ms     int,
    error          text,
    created_at     timestamptz not null default now(),
    unique (application_id, source)
);

-- Результат скоринга: балл, грейд и вклад каждого фактора; входные данные сохраняются снимком.
create table scoring_results (
    id             bigserial primary key,
    application_id uuid          not null references applications (id),
    model_version  varchar(32)   not null,
    score          int           not null,
    grade          varchar(1)    not null,
    pd             numeric(6, 4) not null,
    factors        jsonb         not null,
    inputs         jsonb         not null,
    created_at     timestamptz   not null default now()
);

create index scoring_results_app_idx on scoring_results (application_id, id desc);

-- Решение по заявке: системой или сотрудником; версия политики и снимок входов — для воспроизводимости.
create table decisions (
    id              bigserial primary key,
    application_id  uuid        not null references applications (id),
    outcome         varchar(24) not null check (outcome in ('APPROVED', 'COUNTER_OFFER', 'REJECTED', 'INFO_REQUESTED', 'MANUAL_REVIEW')),
    decided_by      varchar(16) not null check (decided_by in ('SYSTEM', 'EMPLOYEE')),
    employee_id     uuid references users (id),
    policy_version  varchar(32) not null,
    scoring_id      bigint references scoring_results (id),
    recommendation  varchar(24),
    reasons         jsonb       not null,
    client_message  text        not null,
    metrics         jsonb       not null default '{}',
    comment         text,
    created_at      timestamptz not null default now()
);

create index decisions_app_idx on decisions (application_id, id desc);

-- Предложение клиенту (одобрение или контрпредложение).
create table offers (
    id              bigserial primary key,
    application_id  uuid           not null references applications (id),
    decision_id     bigint         not null references decisions (id),
    product_id      uuid           not null references products (id),
    amount          numeric(18, 2) not null,
    term_months     int            not null,
    rate            numeric(5, 2)  not null,
    monthly_payment numeric(18, 2) not null,
    state           varchar(16)    not null default 'ACTIVE' check (state in ('ACTIVE', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'WITHDRAWN')),
    expires_at      timestamptz    not null,
    created_at      timestamptz    not null default now()
);

create index offers_app_idx on offers (application_id, id desc);

-- Запрос информации у клиента (от конвейера или от аналитика).
create table info_requests (
    id                 bigserial primary key,
    application_id     uuid        not null references applications (id),
    requested_by       varchar(16) not null check (requested_by in ('SYSTEM', 'EMPLOYEE')),
    employee_id        uuid references users (id),
    reason_code        varchar(48) not null,
    question           text        not null,
    required_documents jsonb       not null default '[]',
    answer             text,
    state              varchar(16) not null default 'OPEN' check (state in ('OPEN', 'ANSWERED', 'CANCELLED')),
    created_at         timestamptz not null default now(),
    answered_at        timestamptz
);

create index info_requests_app_idx on info_requests (application_id, id desc);
