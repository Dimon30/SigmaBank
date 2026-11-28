-- Одно начисление на приглашение и заключённый кредитный договор.
-- Сумма и время остаются историческими при изменении условий программы.
create table sales_referral_rewards (
    referral_id    uuid primary key references sales_referrals (id),
    application_id uuid not null unique references applications (id),
    contract_id    uuid not null unique references contracts (id),
    amount_rub     numeric(18, 2) not null check (amount_rub >= 0),
    accrued_at     timestamptz not null
);
