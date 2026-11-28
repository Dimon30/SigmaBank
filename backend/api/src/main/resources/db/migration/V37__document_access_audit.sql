create table document_read_audit (
    id bigserial primary key,
    user_id uuid not null,
    application_id uuid not null,
    document_id uuid not null,
    result varchar(16) not null check (result in ('ALLOWED', 'DENIED', 'FAILED')),
    created_at timestamptz not null default now()
);
create index document_read_audit_document_idx on document_read_audit (document_id, created_at desc);

create function forbid_document_read_audit_change() returns trigger language plpgsql as $$
begin
    raise exception 'document_read_audit is append-only';
end;
$$;
create trigger document_read_audit_append_only
    before update or delete on document_read_audit
    for each row execute function forbid_document_read_audit_change();

-- Historical document events keep the document ID, but stop exposing filenames and extracted fields.
drop trigger application_events_append_only on application_events;
update application_events
set payload = jsonb_strip_nulls(jsonb_build_object('documentId', payload->'documentId'))
where type in ('DOCUMENT_UPLOADED', 'DOCUMENT_REMOVED');
create trigger application_events_append_only
    before update or delete on application_events
    for each row execute function forbid_event_change();

create table application_document_grants (
    application_id uuid not null references applications(id),
    user_id uuid not null references users(id),
    granted_by uuid not null references users(id),
    granted_at timestamptz not null default now(),
    revoked_at timestamptz,
    primary key (application_id, user_id)
);

create table company_document_grants (
    company_id uuid not null references companies(id),
    user_id uuid not null references users(id),
    granted_by uuid not null references users(id),
    granted_at timestamptz not null default now(),
    revoked_at timestamptz,
    primary key (company_id, user_id)
);

create table head_company_portfolio (
    company_id uuid not null references companies(id),
    head_id uuid not null references users(id),
    granted_by uuid not null references users(id),
    granted_at timestamptz not null default now(),
    revoked_at timestamptz,
    primary key (company_id, head_id)
);
