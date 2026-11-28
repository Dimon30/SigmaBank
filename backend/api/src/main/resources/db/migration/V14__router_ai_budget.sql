-- Сумма занятого бюджета = подтверждённая стоимость + полная оценка ещё не сверенных вызовов.
create table router_ai_budget_days (
    budget_day     date primary key,
    committed_rub  numeric not null check (committed_rub >= 0),
    quote_exceeded boolean not null default false
);

create table router_ai_reservations (
    id              uuid primary key,
    budget_day      date not null references router_ai_budget_days(budget_day),
    model           text not null,
    max_cost_rub    numeric not null check (max_cost_rub > 0 and max_cost_rub <= 600),
    actual_cost_rub numeric check (actual_cost_rub >= 0),
    reserved_at     timestamptz not null default clock_timestamp(),
    settled_at      timestamptz,
    check ((actual_cost_rub is null) = (settled_at is null))
);
create index router_ai_reservations_day_idx on router_ai_reservations(budget_day);
