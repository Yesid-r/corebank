-- Un millón de transferencias ficticias para medir consultas. Solo en una base de datos aparte: docs/consultas.md
\set ON_ERROR_STOP on
SET session_replication_role = replica; -- Sin triggers ni llaves foráneas: los datos ya nacen equilibrados.
SET synchronous_commit = off;
SELECT setseed(0.42);

INSERT INTO customer
SELECT uuidv7(), 'medicion-' || n, 'CC', n::text, 'Cliente ' || n, 'c' || n || '@example.com', 'ACTIVE'
FROM generate_series(1, 10000) n;
INSERT INTO account (account_id, customer_id, account_number, type, currency, status)
SELECT uuidv7(), customer_id, lpad(document_number, 12, '0'), 'SAVINGS', 'COP', 'ACTIVE' FROM customer;
INSERT INTO account_balance (account_id, balance) SELECT account_id, 1000000 FROM account;
INSERT INTO ledger_account
SELECT uuidv7(), 'CUSTOMER_DEPOSIT', 'CREDIT', account_id, 'COP' FROM account;

CREATE TEMP TABLE numbered AS
SELECT row_number() OVER (ORDER BY account_number) AS n, account_id, ledger_account_id
FROM account JOIN ledger_account USING (account_id);
CREATE UNIQUE INDEX ON numbered (n);
ANALYZE numbered;

-- La cuenta 1 participa en una de cada diez: es la cuenta muy activa.
CREATE TEMP TABLE movement AS
SELECT n, uuidv7() AS transfer_id, uuidv7() AS entry_id, uuidv7() AS event_id,
       CASE WHEN n % 10 = 0 THEN 1 ELSE 2 + floor(random() * 4999)::int END AS source,
       5001 + floor(random() * 5000)::int AS destination,
       (1 + floor(random() * 1000))::numeric(19, 2) AS amount,
       now() - interval '365 days' + n * interval '30 seconds' AS at
FROM generate_series(1, 1000000) n;

INSERT INTO transfer
SELECT m.transfer_id, s.account_id, d.account_id, m.amount, 'COP', 'COMPLETED', NULL, m.at
FROM movement m JOIN numbered s ON s.n = m.source JOIN numbered d ON d.n = m.destination ORDER BY m.n;
INSERT INTO journal_entry
SELECT entry_id, 'TRANSFER', transfer_id, NULL, at, at FROM movement ORDER BY n;
INSERT INTO ledger_entry (journal_entry_id, ledger_account_id, side, amount)
SELECT m.entry_id, a.ledger_account_id, l.side, m.amount
FROM movement m CROSS JOIN LATERAL (VALUES (1, m.source, 'DEBIT'), (2, m.destination, 'CREDIT')) l (line, account, side)
JOIN numbered a ON a.n = l.account
ORDER BY m.n, l.line;
-- Quedan 50 eventos por publicar, como en un momento normal.
INSERT INTO outbox_event
SELECT event_id, 'transfer.completed', transfer_id, '{}', at, CASE WHEN n <= 999950 THEN at END FROM movement;

RESET session_replication_role;
VACUUM ANALYZE;
