create table registration_requests (
    id uuid primary key,
    status varchar(16) not null check (status in ('PENDING', 'APPROVED', 'REJECTED')),
    status_token_hash bytea not null check (octet_length(status_token_hash) = 32),
    applicant_ciphertext bytea,
    applicant_wrapped_key bytea,
    passport_page_2 bytea,
    passport_page_2_wrapped_key bytea,
    passport_page_3 bytea,
    passport_page_3_wrapped_key bytea,
    submitted_at timestamptz not null,
    reviewed_at timestamptz,
    reviewed_by uuid references users(id) on delete set null,
    rejection_message varchar(500),
    check ((status = 'PENDING') = (applicant_ciphertext is not null)),
    check ((status = 'PENDING') = (applicant_wrapped_key is not null)),
    check ((status = 'PENDING') = (passport_page_2 is not null)),
    check ((status = 'PENDING') = (passport_page_2_wrapped_key is not null)),
    check ((status = 'PENDING') = (passport_page_3 is not null)),
    check ((status = 'PENDING') = (passport_page_3_wrapped_key is not null))
);

create index registration_requests_pending_idx
    on registration_requests (submitted_at)
    where status = 'PENDING';

alter table registration_requests set (
    autovacuum_vacuum_scale_factor = 0.02,
    autovacuum_vacuum_threshold = 5
);
