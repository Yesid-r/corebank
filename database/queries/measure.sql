-- Las consultas frecuentes, tal como las hace la API. Resultados: docs/consultas.md
SELECT account_id AS hot FROM account WHERE account_number = '000000000001' \gset
SELECT customer_id AS customer FROM account WHERE account_id = :'hot' \gset
SELECT account_id AS other FROM account WHERE account_number = '000000006000' \gset
SELECT ledger_account_id AS ledger FROM ledger_account WHERE account_id = :'hot' \gset
SELECT percentile_disc(0.5) WITHIN GROUP (ORDER BY ledger_entry_id) AS middle
FROM ledger_entry WHERE ledger_account_id = :'ledger' \gset
\set explain 'EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)'

\echo '== 1. Bloquear las dos cuentas'
:explain SELECT account_id FROM account WHERE account_id IN (:'hot', :'other') ORDER BY account_id FOR NO KEY UPDATE;
\echo '== 2. Extracto: una página a la mitad de la historia'
:explain SELECT j.journal_entry_id, j.type, l.side, l.amount, a.currency, j.transfer_id, j.effective_at, j.recorded_at
FROM ledger_entry l
JOIN ledger_account a USING (ledger_account_id)
JOIN journal_entry j USING (journal_entry_id)
WHERE l.ledger_account_id = (SELECT ledger_account_id FROM ledger_account WHERE account_id = :'hot')
    AND l.ledger_entry_id < :middle
ORDER BY l.ledger_entry_id DESC LIMIT 20;
\echo '== 3. Último asiento de cada cuenta, al registrar uno nuevo'
:explain SELECT max(last.recorded_at)
FROM ledger_account a
CROSS JOIN LATERAL (SELECT j.recorded_at FROM ledger_entry l JOIN journal_entry j USING (journal_entry_id)
                    WHERE l.ledger_account_id = a.ledger_account_id ORDER BY l.ledger_entry_id DESC LIMIT 1) last
WHERE a.account_id IN (:'hot', :'other');
\echo '== 4. Eventos pendientes'
:explain SELECT event_id, type, payload, occurred_at FROM outbox_event WHERE published_at IS NULL
ORDER BY event_id LIMIT 100 FOR UPDATE SKIP LOCKED;
\echo '== 5. Saldo histórico de la cuenta con más movimientos'
:explain SELECT a.currency, coalesce(sum(CASE l.side WHEN a.normal_side THEN l.amount ELSE -l.amount END), 0)
FROM ledger_account a
LEFT JOIN (ledger_entry l JOIN journal_entry j USING (journal_entry_id))
    ON l.ledger_account_id = a.ledger_account_id AND j.effective_at <= now() - interval '180 days' AND j.recorded_at <= 'infinity'
WHERE a.account_id = :'hot' GROUP BY a.currency;
\echo '== 6. Saldo histórico de una cuenta normal'
:explain SELECT a.currency, coalesce(sum(CASE l.side WHEN a.normal_side THEN l.amount ELSE -l.amount END), 0)
FROM ledger_account a
LEFT JOIN (ledger_entry l JOIN journal_entry j USING (journal_entry_id))
    ON l.ledger_account_id = a.ledger_account_id AND j.effective_at <= now() - interval '180 days' AND j.recorded_at <= 'infinity'
WHERE a.account_id = :'other' GROUP BY a.currency;
\echo '== 7. Conciliación: sumar todo el ledger'
:explain SELECT a.account_id, sum(l.amount) FILTER (WHERE l.side = 'DEBIT'), sum(l.amount) FILTER (WHERE l.side = 'CREDIT')
FROM ledger_account a JOIN ledger_entry l USING (ledger_account_id) GROUP BY a.account_id;
\echo '== Uso de cada índice'
SELECT relname AS tabla, indexrelname AS indice, idx_scan AS usos, pg_size_pretty(pg_relation_size(indexrelid)) AS peso
FROM pg_stat_user_indexes ORDER BY pg_relation_size(indexrelid) DESC;
