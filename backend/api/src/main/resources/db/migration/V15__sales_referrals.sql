create table sales_agent_profiles (
    agent_id uuid primary key references users(id),
    program varchar(16) not null check (program in ('EXTERNAL', 'INTERNAL'))
);

insert into sales_agent_profiles(agent_id, program)
select id, 'EXTERNAL' from users where role = 'SALES_AGENT';

create table sales_referrals (
    id uuid primary key,
    agent_id uuid not null references sales_agent_profiles(agent_id),
    request_hash bytea not null check (octet_length(request_hash) = 32),
    token_seed bytea not null check (octet_length(token_seed) = 32),
    token_hash bytea not null unique check (octet_length(token_hash) = 32),
    created_at timestamptz not null default now(),
    expires_at timestamptz not null default (now() + interval '30 days'),
    accepted_at timestamptz,
    accepted_by uuid references users(id),
    application_id uuid unique references applications(id),
    program varchar(16) not null check (program in ('EXTERNAL', 'INTERNAL')),
    reward_rub numeric(18,2) not null check (reward_rub >= 0),
    unique(agent_id, request_hash),
    check (expires_at > created_at),
    check ((accepted_at is null) = (application_id is null)),
    check ((accepted_by is null) = (application_id is null))
);
create index sales_referrals_agent_idx on sales_referrals(agent_id, created_at desc, id);
