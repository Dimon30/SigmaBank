-- Ядро доменной модели: компании, пользователи, продукты, заявки, журнал событий, идемпотентность.

create table companies (
    id                 uuid primary key,
    inn                varchar(12)  not null unique,
    kind               varchar(2)   not null check (kind in ('UL', 'IP')),
    brand              varchar(200),
    ogrn               varchar(15),
    kpp                varchar(9),
    full_name          text,
    short_name         text,
    registered_at      date,
    status             varchar(16),
    status_text        text,
    region_code        varchar(2),
    region_name        varchar(200),
    locality           varchar(200),
    head_name          varchar(200),
    head_title         varchar(200),
    founders           jsonb        not null default '[]',
    authorized_capital numeric(18, 2),
    okved_main         varchar(8),
    okved_main_name    text,
    okved_extra        jsonb        not null default '[]',
    tax_authority      varchar(200),
    registry_synced_at timestamptz,
    created_at         timestamptz  not null default now(),
    updated_at         timestamptz  not null default now()
);

create table users (
    id            uuid primary key,
    login         varchar(64)  not null unique,
    password_hash varchar(100) not null,
    role          varchar(16)  not null check (role in ('CLIENT', 'UNDERWRITER', 'HEAD')),
    full_name     varchar(200) not null,
    position      varchar(200),
    company_id    uuid references companies (id),
    demo_scenario text,
    demo_order    int,
    created_at    timestamptz  not null default now(),
    constraint client_has_company check (role <> 'CLIENT' or company_id is not null)
);

create table products (
    id                      uuid primary key,
    code                    varchar(32)    not null unique,
    name                    varchar(200)   not null,
    tagline                 varchar(300)   not null,
    description             text           not null,
    purposes                jsonb          not null,
    min_amount              numeric(18, 2) not null,
    max_amount              numeric(18, 2) not null,
    min_term_months         int            not null,
    max_term_months         int            not null,
    base_rate               numeric(5, 2)  not null,
    collateral              varchar(16)    not null check (collateral in ('NONE', 'OPTIONAL', 'REQUIRED')),
    guarantee_required      boolean        not null default false,
    min_business_age_months int            not null default 0,
    auto_decision_limit     numeric(18, 2) not null,
    repayment               varchar(16)    not null check (repayment in ('ANNUITY', 'INTEREST_ONLY')),
    documents_threshold     numeric(18, 2) not null,
    required_documents      jsonb          not null default '[]',
    advantages              jsonb          not null default '[]',
    sort_order              int            not null default 0,
    active                  boolean        not null default true,
    check (min_amount <= max_amount and min_term_months <= max_term_months)
);

create sequence application_number_seq start 1001;

create table applications (
    id                  uuid primary key,
    number              varchar(24)  not null unique,
    company_id          uuid         not null references companies (id),
    applicant_id        uuid         not null references users (id),
    product_id          uuid references products (id),
    status              varchar(24)  not null,
    amount              numeric(18, 2),
    term_months         int,
    purpose             varchar(32),
    purpose_description text,
    form                jsonb        not null default '{}',
    bki_consent_at      timestamptz,
    submitted_at        timestamptz,
    decided_at          timestamptz,
    assignee_id         uuid references users (id),
    version             bigint       not null default 0,
    created_at          timestamptz  not null default now(),
    updated_at          timestamptz  not null default now()
);

create index applications_company_idx on applications (company_id, created_at desc);
create index applications_status_idx on applications (status, updated_at);

-- Журнал событий: только добавление. Источник таймлайна клиента, ленты, аудита и SSE-рассылки.
create table application_events (
    id             bigserial primary key,
    application_id uuid         not null references applications (id),
    company_id     uuid         not null references companies (id),
    type           varchar(48)  not null,
    from_status    varchar(24),
    to_status      varchar(24),
    actor_type     varchar(16)  not null check (actor_type in ('CLIENT', 'EMPLOYEE', 'SYSTEM')),
    actor_id       uuid,
    actor_name     varchar(200),
    payload        jsonb        not null default '{}',
    created_at     timestamptz  not null default now()
);

create index application_events_app_idx on application_events (application_id, id);
create index application_events_company_idx on application_events (company_id, id);

create function forbid_event_change() returns trigger language plpgsql as $$
begin
    raise exception 'application_events — журнал только для добавления';
end;
$$;

create trigger application_events_append_only
    before update or delete on application_events
    for each row execute function forbid_event_change();

create table idempotency_keys (
    user_id         uuid         not null,
    key             varchar(100) not null,
    operation       varchar(100) not null,
    response_status int          not null,
    response_body   jsonb,
    created_at      timestamptz  not null default now(),
    primary key (user_id, key)
);
