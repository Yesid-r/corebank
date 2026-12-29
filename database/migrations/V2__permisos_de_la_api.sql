-- La API solo recibe lo que necesita. Sin UPDATE ni DELETE sobre el ledger, la inmutabilidad (RN-06)
-- no depende de que nadie se equivoque en el código.
-- El usuario con contraseña se crea fuera de las migraciones: una contraseña no debe quedar en git.
CREATE ROLE corebank_api_role NOLOGIN;

GRANT USAGE ON SCHEMA public TO corebank_api_role;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO corebank_api_role;
REVOKE ALL ON flyway_schema_history FROM corebank_api_role;

GRANT INSERT ON customer, account, account_balance, ledger_account, transfer,
    journal_entry, ledger_entry, idempotency_record, outbox_event TO corebank_api_role;

GRANT UPDATE (status) ON customer, account TO corebank_api_role;
GRANT UPDATE (balance, version, updated_at) ON account_balance TO corebank_api_role;
GRANT UPDATE (transfer_id) ON idempotency_record TO corebank_api_role;
GRANT UPDATE (published_at) ON outbox_event TO corebank_api_role;
