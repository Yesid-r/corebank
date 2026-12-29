-- CoreBank 360: esquema inicial.
-- Las reglas RN-xx están en docs/business-rules.md. Lo que protege el dinero se repite aquí a propósito:
-- la base de datos debe sostenerlo aunque el código Java tenga un error.

CREATE TABLE customer (
    customer_id      uuid PRIMARY KEY,
    identity_subject text NOT NULL UNIQUE,
    document_type    text NOT NULL,
    document_number  text NOT NULL,
    full_name        text NOT NULL,
    email            text NOT NULL,
    status           text NOT NULL CHECK (status IN ('ACTIVE', 'BLOCKED', 'INACTIVE')),
    UNIQUE (document_type, document_number)
);

CREATE TABLE account (
    account_id     uuid PRIMARY KEY,
    customer_id    uuid NOT NULL REFERENCES customer,
    account_number text NOT NULL UNIQUE,
    type           text NOT NULL CHECK (type IN ('SAVINGS', 'CHECKING')),
    currency       text NOT NULL CHECK (currency = 'COP'),
    status         text NOT NULL CHECK (status IN ('ACTIVE', 'BLOCKED', 'CLOSED')),
    created_at     timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX account_customer_idx ON account (customer_id);

-- Proyección del ledger (ADR-001). RN-04: nunca negativo.
CREATE TABLE account_balance (
    account_id uuid PRIMARY KEY REFERENCES account,
    balance    numeric(19, 2) NOT NULL DEFAULT 0 CHECK (balance >= 0),
    version    bigint NOT NULL DEFAULT 0,
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE ledger_account (
    ledger_account_id uuid PRIMARY KEY,
    kind              text NOT NULL CHECK (kind IN ('CUSTOMER_DEPOSIT', 'FUNDING')),
    normal_side       text NOT NULL CHECK (normal_side IN ('DEBIT', 'CREDIT')),
    account_id        uuid UNIQUE REFERENCES account,
    currency          text NOT NULL CHECK (currency = 'COP'),
    CHECK ((kind = 'CUSTOMER_DEPOSIT' AND account_id IS NOT NULL AND normal_side = 'CREDIT')
        OR (kind = 'FUNDING' AND account_id IS NULL AND normal_side = 'DEBIT'))
);
CREATE UNIQUE INDEX ledger_account_funding_idx ON ledger_account (currency) WHERE kind = 'FUNDING';

CREATE TABLE transfer (
    transfer_id            uuid PRIMARY KEY,
    source_account_id      uuid NOT NULL REFERENCES account,
    destination_account_id uuid NOT NULL REFERENCES account,
    amount                 numeric(19, 2) NOT NULL CHECK (amount > 0),
    currency               text NOT NULL CHECK (currency = 'COP'),
    status                 text NOT NULL CHECK (status IN ('COMPLETED', 'REJECTED')),
    rejection_reason       text CHECK (rejection_reason IN ('INSUFFICIENT_FUNDS', 'ACCOUNT_NOT_OPERATIONAL')),
    created_at             timestamptz NOT NULL,
    CHECK (source_account_id <> destination_account_id),
    CHECK ((status = 'REJECTED') = (rejection_reason IS NOT NULL))
);
CREATE INDEX transfer_source_idx ON transfer (source_account_id, created_at DESC);
CREATE INDEX transfer_destination_idx ON transfer (destination_account_id, created_at DESC);

CREATE TABLE journal_entry (
    journal_entry_id  uuid PRIMARY KEY,
    type              text NOT NULL CHECK (type IN ('OPENING', 'TRANSFER', 'REVERSAL', 'ADJUSTMENT')),
    transfer_id       uuid UNIQUE REFERENCES transfer,
    reverses_entry_id uuid UNIQUE REFERENCES journal_entry, -- RN-06: se reversa una sola vez
    effective_at      timestamptz NOT NULL,                 -- RN-09: cuándo aplica
    recorded_at       timestamptz NOT NULL,                 -- RN-09: cuándo lo supo el sistema
    CHECK (effective_at <= recorded_at),
    CHECK ((type = 'TRANSFER') = (transfer_id IS NOT NULL)),
    CHECK ((type = 'REVERSAL') = (reverses_entry_id IS NOT NULL))
);

-- BIGINT y no UUID (ADR-006): es la tabla que más crece y su identificador nunca sale de la base de datos.
CREATE TABLE ledger_entry (
    ledger_entry_id   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    journal_entry_id  uuid NOT NULL REFERENCES journal_entry,
    ledger_account_id uuid NOT NULL REFERENCES ledger_account,
    side              text NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
    amount            numeric(19, 2) NOT NULL CHECK (amount > 0)
);
CREATE INDEX ledger_entry_journal_idx ON ledger_entry (journal_entry_id);
CREATE INDEX ledger_entry_account_idx ON ledger_entry (ledger_account_id);

-- RN-05: se comprueba en el COMMIT, cuando ya están todas las líneas.
CREATE FUNCTION check_journal_entry_balanced() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    debits  numeric;
    credits numeric;
    lines   integer;
    currencies integer;
BEGIN
    SELECT coalesce(sum(l.amount) FILTER (WHERE l.side = 'DEBIT'), 0),
           coalesce(sum(l.amount) FILTER (WHERE l.side = 'CREDIT'), 0),
           count(*),
           count(DISTINCT a.currency)
    INTO debits, credits, lines, currencies
    FROM ledger_entry l
    JOIN ledger_account a USING (ledger_account_id)
    WHERE l.journal_entry_id = NEW.journal_entry_id;

    IF lines < 2 OR debits <> credits OR currencies <> 1 THEN
        RAISE EXCEPTION 'Asiento % desequilibrado: % líneas, débitos %, créditos %',
            NEW.journal_entry_id, lines, debits, credits USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END $$;

CREATE CONSTRAINT TRIGGER journal_entry_balanced AFTER INSERT ON journal_entry
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_journal_entry_balanced();
-- También en las líneas: sin este trigger se podría agregar una línea suelta a un asiento ya confirmado.
CREATE CONSTRAINT TRIGGER ledger_entry_balanced AFTER INSERT ON ledger_entry
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_journal_entry_balanced();

-- RN-07. transfer_id empieza vacío y se completa en la misma transacción.
CREATE TABLE idempotency_record (
    customer_id uuid NOT NULL REFERENCES customer,
    idem_key    text NOT NULL,
    fingerprint text NOT NULL,
    transfer_id uuid REFERENCES transfer,
    created_at  timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (customer_id, idem_key)
);

CREATE TABLE outbox_event (
    event_id     uuid PRIMARY KEY,
    type         text NOT NULL,
    aggregate_id uuid NOT NULL,
    payload      jsonb NOT NULL,
    occurred_at  timestamptz NOT NULL,
    published_at timestamptz
);
-- Solo indexa lo pendiente, así que se mantiene pequeño aunque la tabla crezca.
CREATE INDEX outbox_event_pending_idx ON outbox_event (event_id) WHERE published_at IS NULL;

INSERT INTO ledger_account (ledger_account_id, kind, normal_side, currency)
VALUES ('00000000-0000-7000-8000-000000000001', 'FUNDING', 'DEBIT', 'COP');
