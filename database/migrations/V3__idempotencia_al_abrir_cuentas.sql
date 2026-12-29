-- Abrir una cuenta con fondos también mueve dinero, así que un reintento no puede abrir dos (RN-07).
-- V1 y V2 ya se publicaron: una migración publicada no se edita, se agrega otra.
ALTER TABLE idempotency_record
    ADD COLUMN account_id uuid REFERENCES account,
    ADD CONSTRAINT idempotency_record_single_result CHECK (num_nonnulls(transfer_id, account_id) <= 1);

GRANT UPDATE (account_id) ON idempotency_record TO corebank_api_role;
