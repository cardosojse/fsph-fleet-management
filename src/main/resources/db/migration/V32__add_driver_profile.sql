-- Existing user-linked drivers remain valid; new registration collects the profile.
-- Date of issue can be unknown when an initial CNH is registered; do not invent it.
ALTER TABLE driver_licenses ALTER COLUMN issued_on DROP NOT NULL;

ALTER TABLE drivers
    ADD COLUMN cpf VARCHAR(11),
    ADD COLUMN phone VARCHAR(20),
    ADD COLUMN employee_number VARCHAR(50);

ALTER TABLE drivers
    ADD CONSTRAINT chk_drivers_cpf_format CHECK (cpf IS NULL OR cpf ~ '^[0-9]{11}$'),
    ADD CONSTRAINT chk_drivers_phone_format CHECK (phone IS NULL OR phone ~ '^[0-9]{10,13}$'),
    ADD CONSTRAINT chk_drivers_employee_number CHECK (employee_number IS NULL OR btrim(employee_number) <> '');

CREATE UNIQUE INDEX ux_drivers_cpf ON drivers (cpf) WHERE cpf IS NOT NULL;
CREATE UNIQUE INDEX ux_drivers_employee_number
    ON drivers (upper(btrim(employee_number))) WHERE employee_number IS NOT NULL;
