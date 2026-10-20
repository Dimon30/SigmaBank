-- Регистрация в кабинете: контакты представителя компании и момент согласия на обработку персональных данных (152-ФЗ).
alter table users
    add column phone         varchar(16),
    add column email         varchar(254),
    add column pd_consent_at timestamptz;

create unique index users_email_idx on users (lower(email)) where email is not null;
