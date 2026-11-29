CREATE TABLE fleet_import_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    file_sha256 CHAR(64) NOT NULL UNIQUE,
    actor_user_id UUID NOT NULL REFERENCES users(id),
    imported_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    vehicle_count INTEGER NOT NULL,
    driver_count INTEGER NOT NULL,
    supplier_count INTEGER NOT NULL DEFAULT 0,
    link_count INTEGER NOT NULL DEFAULT 0
);
