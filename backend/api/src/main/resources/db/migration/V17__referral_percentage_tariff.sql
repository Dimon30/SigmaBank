-- Old invitations keep the fixed commission promised when they were created.
alter table sales_referrals
    alter column reward_rub drop not null,
    add column reward_rate_percent numeric(7,4),
    add column reward_cap_rub numeric(18,2),
    add constraint sales_referrals_tariff_check check (
        (reward_rub is not null and reward_rate_percent is null and reward_cap_rub is null)
        or
        (reward_rub is null and reward_rate_percent is not null and reward_cap_rub is not null
            and reward_rate_percent > 0 and reward_rate_percent <= 100 and reward_cap_rub > 0)
    );
