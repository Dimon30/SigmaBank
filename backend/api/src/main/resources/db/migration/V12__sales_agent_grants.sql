create table sales_agent_grants (
    application_id uuid primary key references applications(id),
    agent_id       uuid not null references users(id),
    granted_by     uuid not null references users(id),
    phase          varchar(16) not null default 'EDITING' check (phase in ('EDITING', 'REVIEW')),
    comment        varchar(2000),
    granted_at     timestamptz not null default now(),
    expires_at     timestamptz not null default (now() + interval '30 days'),
    check (expires_at > granted_at)
);
create index sales_agent_grants_portfolio_idx on sales_agent_grants(agent_id, expires_at);

alter table application_events drop constraint application_events_actor_type_check;
alter table application_events add check (actor_type in ('CLIENT', 'EMPLOYEE', 'SYSTEM', 'SALES_AGENT'));
