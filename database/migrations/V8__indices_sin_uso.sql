-- Ninguna consulta usa estos índices: el extracto sale del ledger. Cada transferencia pagaba por mantenerlos
-- (docs/consultas.md).
DROP INDEX transfer_source_idx;
DROP INDEX transfer_destination_idx;
