-- A turn is one indivisible question/answer. The wrapped key and authenticated ciphertext
-- contain the author display name, messages, considered options and accumulated preferences.
create table purchase_option_turns (
    company_id uuid not null references companies(id),
    application_id uuid not null references applications(id) on delete cascade,
    turn_no bigint not null check (turn_no > 0),
    request_id uuid not null,
    author_id uuid not null references users(id),
    revision text not null,
    created_at timestamptz not null default now(),
    ciphertext bytea not null,
    wrapped_key bytea not null,
    primary key (company_id, application_id, turn_no),
    unique (company_id, application_id, request_id)
);
create index purchase_option_turns_application on purchase_option_turns (application_id);
