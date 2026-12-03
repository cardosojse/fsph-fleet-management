CREATE TABLE driver_documents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    driver_id UUID NOT NULL REFERENCES drivers (id),
    type VARCHAR(30) NOT NULL,
    filename VARCHAR(180) NOT NULL,
    content_type VARCHAR(30) NOT NULL,
    size_bytes BIGINT NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    revision INTEGER NOT NULL,
    previous_document_id UUID REFERENCES driver_documents (id),
    uploaded_by UUID NOT NULL REFERENCES users (id),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT chk_driver_documents_type CHECK (type IN ('CNH', 'IDENTIDADE', 'COMPROVANTE_RESIDENCIA', 'COMPROVANTE_VINCULO')),
    CONSTRAINT chk_driver_documents_filename CHECK (btrim(filename) <> ''),
    CONSTRAINT chk_driver_documents_content_type CHECK (content_type IN ('application/pdf', 'image/jpeg', 'image/png')),
    CONSTRAINT chk_driver_documents_size CHECK (size_bytes BETWEEN 1 AND 5242880),
    CONSTRAINT chk_driver_documents_sha256 CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_driver_documents_status CHECK (status IN ('ACTIVE', 'REPLACED')),
    CONSTRAINT chk_driver_documents_revision CHECK (revision > 0),
    CONSTRAINT ux_driver_documents_revision UNIQUE (driver_id, type, revision)
);

CREATE UNIQUE INDEX ux_driver_documents_active_type
    ON driver_documents (driver_id, type) WHERE status = 'ACTIVE';
CREATE INDEX ix_driver_documents_history ON driver_documents (driver_id, created_at DESC);

-- Binary data lives in PostgreSQL alongside its metadata and participates in the same transaction/backups.
-- A separate table prevents metadata queries and JSON responses from loading or exposing document contents.
CREATE TABLE driver_document_contents (
    document_id UUID PRIMARY KEY REFERENCES driver_documents (id),
    file_content BYTEA NOT NULL,
    CONSTRAINT chk_driver_document_contents_size CHECK (octet_length(file_content) BETWEEN 1 AND 5242880)
);
