alter table process_tasks add column lease_token uuid;
create table background_jobs (
 id uuid primary key, kind text not null, dedupe_key text not null unique,
 payload jsonb not null, result text, state text not null default 'PENDING'
 check (state in ('PENDING','RUNNING','DONE','FAILED')),
 attempts int not null default 0, run_at timestamptz not null default now(),
 lease_token uuid, lease_until timestamptz, last_error text,
 created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create index background_jobs_ready on background_jobs(kind, run_at) where state in ('PENDING','RUNNING');
alter table documents drop constraint if exists documents_status_check;
alter table documents add constraint documents_status_check check (status in ('UPLOADED','PROCESSING','RECOGNIZED','UNRECOGNIZED','FAILED'));
create index if not exists application_events_company_cursor on application_events(company_id,id);
