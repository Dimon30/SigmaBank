-- Separate from the agreed commercial order and the bank offer. The original snapshots stay immutable.
create table purchase_option_selections (
    id bigint generated always as identity primary key,
    application_id uuid not null references applications(id),
    order_id uuid not null references sales_orders(referral_id),
    offer_id bigint not null references offers(id),
    actor_id uuid not null references users(id),
    request_key uuid not null,
    previous_revision text not null,
    option_id text not null,
    items jsonb not null check (jsonb_typeof(items) = 'array' and jsonb_array_length(items) > 0),
    total_rub numeric(18,2) not null check (total_rub > 0),
    own_funds_rub numeric(18,2) not null check (own_funds_rub >= 0 and own_funds_rub < total_rub),
    created_at timestamptz not null default now(),
    unique(application_id, request_key)
);
create index purchase_option_current_order on purchase_option_selections(order_id, id desc);
