-- El extracto lee los movimientos de una cuenta del más nuevo al más viejo. Con el identificador dentro del
-- índice, PostgreSQL salta a la página pedida sin ordenar ni descartar filas (docs/decisiones.md, 31).
CREATE INDEX ledger_entry_statement_idx ON ledger_entry (ledger_account_id, ledger_entry_id);
-- El índice anterior queda cubierto por el nuevo: mantener ambos solo haría más lento cada movimiento.
DROP INDEX ledger_entry_account_idx;
