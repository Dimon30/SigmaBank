CREATE TABLE IF NOT EXISTS runs (
    id uuid PRIMARY KEY,
    commit_id text NOT NULL,
    branch text NOT NULL,
    kind text NOT NULL CHECK (kind IN ('code', 'performance', 'browser', 'ci')),
    environment text NOT NULL,
    methodology text NOT NULL,
    fingerprint text NOT NULL,
    conditions jsonb NOT NULL,
    captured_at timestamptz NOT NULL DEFAULT now(),
    status text NOT NULL CHECK (status IN ('ok', 'failed', 'partial'))
);
CREATE INDEX IF NOT EXISTS runs_version_idx ON runs(commit_id, kind, captured_at DESC);
CREATE TABLE IF NOT EXISTS measurements (
    run_id uuid NOT NULL REFERENCES runs(id),
    component text NOT NULL,
    entity text NOT NULL,
    metric text NOT NULL,
    value double precision NOT NULL,
    unit text NOT NULL,
    PRIMARY KEY(run_id, component, entity, metric)
);
CREATE TABLE IF NOT EXISTS details (
    run_id uuid PRIMARY KEY REFERENCES runs(id),
    payload jsonb NOT NULL
);
CREATE TABLE IF NOT EXISTS deployments (
    id uuid PRIMARY KEY,
    commit_id text NOT NULL,
    environment text NOT NULL,
    deployed_at timestamptz NOT NULL DEFAULT now()
);

-- У Grafana только чтение. Пароль роли задаёт entrypoint из отдельного секрета.
DO $$ BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'metrics_reader') THEN
        CREATE ROLE metrics_reader LOGIN;
    END IF;
END $$;
GRANT USAGE ON SCHEMA public TO metrics_reader;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO metrics_reader;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO metrics_reader;
