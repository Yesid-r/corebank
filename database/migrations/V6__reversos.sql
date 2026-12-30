-- Cada intento de reverso queda registrado, también el que no se pudo hacer y espera a una persona.
CREATE TABLE reversal (
    reversal_id  uuid PRIMARY KEY,
    transfer_id  uuid NOT NULL REFERENCES transfer,
    status       text NOT NULL CHECK (status IN ('COMPLETED', 'REVIEW_REQUIRED')),
    reason       text NOT NULL CHECK (length(reason) BETWEEN 1 AND 500),
    requested_by text NOT NULL,
    created_at   timestamptz NOT NULL
);
-- RN-06 también para la solicitud: puede haber varios intentos, pero uno solo completado.
CREATE UNIQUE INDEX reversal_completed_idx ON reversal (transfer_id) WHERE status = 'COMPLETED';

GRANT SELECT, INSERT ON reversal TO corebank_api_role;
