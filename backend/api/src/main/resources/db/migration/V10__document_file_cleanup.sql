-- Намерение записывается до файлового ввода-вывода и отменяется в транзакции сохранения документа.
-- Поэтому сбой процесса или хранилища не теряет задачу очистки незакреплённого файла.
create table document_file_tasks (
    storage_key text primary key,
    kind text not null check (kind in ('UPLOAD', 'DELETE')),
    attempts integer not null default 0,
    available_at timestamptz not null,
    created_at timestamptz not null default now()
);
create index document_file_tasks_due_idx on document_file_tasks (available_at);
