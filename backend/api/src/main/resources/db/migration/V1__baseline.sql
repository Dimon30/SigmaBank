-- Базовая миграция каркаса. Доменная схема (заявки, события, очередь задач и т. д.) добавляется в Ф1–Ф2.
create table app_meta (
    key        varchar(64) primary key,
    value      text        not null,
    updated_at timestamptz not null default now()
);

insert into app_meta (key, value) values ('schema', 'smart-credit');
