-- Старые черновики создавались в момент сверки паспорта. Сохраняем время и порядок их отображения.
-- Индексы лент, созданные V40, при переименовании продолжают ссылаться на время создания.
alter table in_person_drafts rename column passport_checked_at to created_at;
alter table in_person_drafts
    add column passport_checked_at timestamptz,
    add column order_item varchar(300),
    add column order_price numeric(18,2),
    add column own_contribution numeric(18,2);

update in_person_drafts set passport_checked_at = created_at;
alter table in_person_drafts alter column passport_checked_at set default now();

alter table in_person_drafts add constraint in_person_purchase_or_passport check (
    (passport_checked_at is not null and order_item is null and order_price is null and own_contribution is null)
    or
    (passport_checked_at is null and order_item is not null and btrim(order_item) <> ''
        and order_price is not null and own_contribution is not null
        and order_price > 0 and own_contribution >= 0 and own_contribution < order_price
        and amount = order_price - own_contribution)
);
