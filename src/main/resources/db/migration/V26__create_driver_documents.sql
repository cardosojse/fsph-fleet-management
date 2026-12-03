CREATE TABLE driver_documents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    driver_id UUID NOT NULL REFERENCES drivers(id),
    license_id UUID REFERENCES driver_licenses(id),
    filename VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    content BYTEA NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_driver_document_size CHECK (octet_length(content) BETWEEN 1 AND 5242880)
);
CREATE INDEX ix_driver_documents_driver ON driver_documents(driver_id, created_at DESC);
