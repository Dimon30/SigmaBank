-- The commercial order shares the identity of exactly one referral and can fund one application.
create table sales_orders (
    referral_id uuid primary key references sales_referrals(id),
    number bigint generated always as identity unique,
    source text not null check (source in ('SHOP','AGENT')),
    merchant_name text not null,
    items jsonb not null check (jsonb_typeof(items) = 'array' and jsonb_array_length(items) > 0),
    total_rub numeric(18,2) not null check (total_rub > 0),
    own_funds_rub numeric(18,2) check (own_funds_rub >= 0 and own_funds_rub < total_rub),
    paid_at timestamptz
);
