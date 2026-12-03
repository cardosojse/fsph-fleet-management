CREATE TABLE report_snapshots (
    id UUID PRIMARY KEY,
    namespace VARCHAR(80) NOT NULL,
    payload TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_report_snapshots_expiration ON report_snapshots(expires_at);
