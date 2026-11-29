-- Адресат может зарегистрироваться после очной встречи. ИНН не создаёт компанию или пользователя.
create table in_person_drafts (
    id uuid primary key,
    agent_id uuid not null references sales_agent_profiles(agent_id),
    request_key uuid not null,
    inn varchar(12) not null check (inn ~ '^([0-9]{10}|[0-9]{12})$'),
    product_code varchar(64) not null references products(code),
    purpose varchar(40) not null,
    amount numeric(18,2) not null check (amount > 0),
    term_months integer not null check (term_months > 0),
    description varchar(1000),
    passport_checked_at timestamptz not null default now(),
    program varchar(16) not null check (program in ('EXTERNAL', 'INTERNAL')),
    reward_rate_percent numeric(7,4) not null check (reward_rate_percent > 0 and reward_rate_percent <= 100),
    reward_cap_rub numeric(18,2) not null check (reward_cap_rub > 0),
    declined_by uuid references users(id),
    declined_at timestamptz,
    unique (agent_id, request_key),
    check ((declined_at is null) = (declined_by is null))
);
create index in_person_drafts_company_idx on in_person_drafts(inn, passport_checked_at desc);
create index in_person_drafts_agent_idx on in_person_drafts(agent_id, passport_checked_at desc);

-- Очная атрибуция появляется только при принятии клиентом. Ей никогда не выдаётся публичный токен.
alter table sales_referrals alter column token_seed drop not null, alter column token_hash drop not null;
alter table sales_referrals add constraint sales_referrals_token_pair check (
    (token_seed is not null and token_hash is not null)
    or (token_seed is null and token_hash is null and application_id is not null)
);

-- Все клиентские выборки используют одинаковую область видимости личной копии.
create function client_application_visible(app_id uuid, viewer_id uuid, tenant_id uuid, demo boolean)
returns boolean language sql stable as $$
    select exists (
        select 1 from applications a where a.id = app_id and a.company_id = tenant_id
        and (
            not exists (select 1 from sales_referrals f join in_person_drafts d on d.id = f.id
                        where f.application_id = a.id)
            or (a.applicant_id = viewer_id and exists (
                select 1 from company_authorities c join users u on u.id = c.representative_id and u.company_id = c.company_id
                where c.representative_id = viewer_id and c.company_id = tenant_id and u.role = 'CLIENT'
                  and c.status = 'CONFIRMED' and (not c.fixture_confirmation or demo)
            ))
        )
    )
$$;
