-- Самодекларация при регистрации открывает проверку. Решение по ней принимает назначенный руководитель.
create table company_authorities (
    id uuid primary key default gen_random_uuid(),
    representative_id uuid not null references users(id) on delete cascade,
    company_id uuid not null references companies(id) on delete cascade,
    reviewer_id uuid references users(id),
    status text not null default 'PENDING' check (status in ('PENDING','CONFIRMED','REVOKED')),
    version int not null default 0 check (version >= 0),
    fixture_confirmation boolean not null default false,
    created_at timestamptz not null default now(),
    unique (representative_id,company_id)
);

create index company_authority_by_reviewer on company_authorities(reviewer_id,status,created_at,id);

create table company_authority_decisions (
    authority_id uuid not null references company_authorities(id) on delete cascade,
    version int not null,
    confirmed boolean not null,
    reviewer_id uuid not null references users(id),
    decided_at timestamptz not null default now(),
    primary key(authority_id,version)
);

-- Стабильный выбор ровно одного проверяющего из имеющихся руководителей.
create function authority_reviewer(representative uuid) returns uuid
language sql stable as $$
    select id from users where role='HEAD' order by md5(representative::text || id::text), id limit 1
$$;

insert into company_authorities(representative_id,company_id,reviewer_id)
select id,company_id,authority_reviewer(id) from users where role='CLIENT';

-- Открываем проверку атомарно с созданием учётной записи, включая регистрации через другие модули.
create function enqueue_authority_review() returns trigger language plpgsql as $$
begin
    insert into company_authorities(representative_id,company_id,reviewer_id)
    values (new.id,new.company_id,authority_reviewer(new.id));
    return new;
end;
$$;

create trigger client_authority_review after insert on users
for each row when (new.role='CLIENT') execute function enqueue_authority_review();
