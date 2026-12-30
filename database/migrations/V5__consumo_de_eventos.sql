-- Qué eventos ya produjo efecto cada consumidor. La llave primaria es la que impide repetirlos.
CREATE TABLE processed_event (
    consumer     text NOT NULL,
    event_id     uuid NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (consumer, event_id)
);

-- Sin llave única por evento a propósito: evitar repetidos es trabajo de processed_event, igual para todo consumidor.
CREATE TABLE audit_record (
    audit_id    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id    uuid NOT NULL,
    type        text NOT NULL,
    subject_id  uuid NOT NULL,
    detail      jsonb NOT NULL,
    occurred_at timestamptz NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX audit_record_subject_idx ON audit_record (subject_id);

-- Solo agregar y leer: una auditoría que se puede corregir no sirve como prueba.
GRANT SELECT, INSERT ON processed_event, audit_record TO corebank_api_role;
