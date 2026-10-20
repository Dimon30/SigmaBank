-- Оформление кредита и персональная лента клиента.

-- Договор: подписание простой электронной подписью (63-ФЗ, ст. 9) и выдача через АБС.
create table contracts (
    id                 uuid primary key,
    application_id     uuid        not null unique references applications (id),
    offer_id           bigint      not null references offers (id),
    number             varchar(32) not null unique,
    document_hash      varchar(64) not null,
    signature_id       varchar(64),
    signed_at          timestamptz,
    disbursement_id    varchar(64),
    loan_account       varchar(20),
    settlement_account varchar(20),
    disbursed_at       timestamptz,
    schedule           jsonb       not null default '[]',
    created_at         timestamptz not null default now()
);

create sequence contract_number_seq start 1001;

-- Материалы ленты (новости, советы, предложения) с правилами таргетинга:
-- {"kinds":["IP","UL"], "sections":["I"], "stages":["REJECTED"], "smb":["MICRO"], "bankClient":true}
create table content_items (
    id           uuid primary key,
    kind         varchar(16)  not null check (kind in ('NEWS', 'TIP', 'OFFER')),
    title        varchar(200) not null,
    body         text         not null,
    link         varchar(200),
    link_title   varchar(100),
    targeting    jsonb        not null default '{}',
    priority     int          not null default 0,
    published_at timestamptz  not null default now()
);

create table feed_reads (
    user_id  uuid         not null references users (id),
    item_key varchar(100) not null,
    read_at  timestamptz  not null default now(),
    primary key (user_id, item_key)
);
