alter table in_person_drafts add column order_lines jsonb not null default '[]'::jsonb
    check (jsonb_typeof(order_lines) = 'array');
alter table in_person_drafts drop constraint in_person_purchase_or_passport;
alter table in_person_drafts add constraint in_person_purchase_or_passport check (
    (passport_checked_at is not null and order_item is null and order_price is null
        and own_contribution is null and jsonb_array_length(order_lines) = 0)
    or
    (order_item is not null and btrim(order_item) <> '' and order_price is not null
        and own_contribution is not null and own_contribution >= 0 and own_contribution < order_price
        and amount = order_price - own_contribution
        and (passport_checked_at is null or jsonb_array_length(order_lines) > 0))
);

-- Согласованный до детализации заказ сохраняет свою цену одной неделимой позицией.
insert into sales_orders(referral_id, source, merchant_name, items, total_rub, own_funds_rub)
select d.id, 'AGENT', u.full_name, jsonb_build_array(jsonb_build_object(
    'sku', 'IN_PERSON_ITEM', 'name', d.order_item, 'quantity', 1, 'unitPriceRub', d.order_price
)), d.order_price, d.own_contribution
from in_person_drafts d
join sales_referrals f on f.id = d.id
join users u on u.id = d.agent_id
where f.application_id is not null and d.order_item is not null
on conflict (referral_id) do nothing;
