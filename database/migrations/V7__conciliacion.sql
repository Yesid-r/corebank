CREATE TABLE reconciliation_run (
    run_id           uuid PRIMARY KEY,
    checked_at       timestamptz NOT NULL,
    accounts_checked bigint NOT NULL,
    total_debits     numeric(38, 2) NOT NULL,
    total_credits    numeric(38, 2) NOT NULL
);

-- RN-10: informa, nunca corrige.
CREATE TABLE reconciliation_difference (
    difference_id       uuid PRIMARY KEY,
    account_id          uuid NOT NULL REFERENCES account,
    operational_balance numeric(19, 2) NOT NULL,
    ledger_balance      numeric(38, 2) NOT NULL,
    first_run_id        uuid NOT NULL REFERENCES reconciliation_run,
    last_run_id         uuid NOT NULL REFERENCES reconciliation_run,
    status              text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'REVIEWED')),
    review_note         text CHECK (length(review_note) BETWEEN 1 AND 500),
    reviewed_by         text,
    reviewed_at         timestamptz,
    CHECK ((status = 'REVIEWED') = (review_note IS NOT NULL AND reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL))
);
-- Una diferencia que sigue ahí mañana es la misma, no una nueva.
CREATE UNIQUE INDEX reconciliation_difference_open_idx ON reconciliation_difference (account_id) WHERE status = 'OPEN';

GRANT SELECT, INSERT ON reconciliation_run, reconciliation_difference TO corebank_api_role;
GRANT UPDATE (operational_balance, ledger_balance, last_run_id, status, review_note, reviewed_by, reviewed_at)
    ON reconciliation_difference TO corebank_api_role;
