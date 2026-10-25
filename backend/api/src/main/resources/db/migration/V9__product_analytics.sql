create table product_events (
    id bigserial primary key,
    user_id uuid not null references users(id),
    company_id uuid not null references companies(id),
    application_id uuid references applications(id),
    event_type varchar(40) not null,
    step varchar(40),
    created_at timestamptz not null default now()
);

create index product_events_created_idx on product_events(created_at, event_type);
create index product_events_user_idx on product_events(user_id, created_at);
