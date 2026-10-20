-- Документы клиента: сам файл лежит в хранилище (volume documents), здесь — метаданные,
-- способ распознавания и извлечённые показатели. Сверку с заявкой и источниками считаем при показе,
-- чтобы она учитывала актуальные данные заявки.
create table documents (
    id             uuid primary key,
    application_id uuid not null references applications (id),
    company_id     uuid not null references companies (id),
    uploaded_by    uuid not null references users (id),
    file_name      text not null,
    content_type   text not null,
    size_bytes     bigint not null,
    sha256         text not null,
    storage_key    text not null,
    status         text not null check (status in ('RECOGNIZED', 'UNRECOGNIZED', 'FAILED')),
    method         text check (method in ('PDF_TEXT', 'OCR')),
    kind           text check (kind in ('INCOME_STATEMENT', 'USN_DECLARATION')),
    doc_inn        text,
    doc_year       int,
    unit           text,
    -- Код строки → значение в рублях
    lines          jsonb not null default '{}'::jsonb,
    recognition_ms int,
    error          text,
    created_at     timestamptz not null default now()
);

create index documents_application_idx on documents (application_id, created_at);
