# ADR-001: El ledger es la autoridad y el saldo es una proyección

**Estado:** aceptado · **Fecha:** 28 de diciembre de 2026 · **Decide:** Dairo

## Contexto

Autorizar un débito exige conocer el saldo al instante. Una auditoría exige explicar cómo se llegó a él. Un solo dato no resuelve bien ambas necesidades.

## Opciones

| Opción | A favor | En contra |
|---|---|---|
| Solo una columna de saldo | Simple y rápida | No explica el pasado ni permite detectar errores |
| Solo ledger, sumando cada vez | Una única verdad | La lectura se encarece con cada movimiento, y no hay una fila natural que bloquear |
| Ledger y saldo actualizado por eventos | Escrituras desacopladas | Se podría autorizar un débito con un saldo atrasado |
| **Ledger y saldo en la misma transacción** | Lectura rápida, historia completa y sin desfase | Cada transferencia escribe más y las cuentas muy activas se disputan |

## Decisión

El ledger es la autoridad. `account_balance` es una proyección que se actualiza en la misma transacción que el asiento. Si difieren, el ledger tiene la razón y la diferencia se investiga.

La base de datos protege el ledger con permisos sin `UPDATE` ni `DELETE`, y con un trigger diferido que comprueba el equilibrio en el `COMMIT`. El trigger debe estar en el asiento **y en las líneas**. En el experimento, con el trigger solo en el asiento, PostgreSQL aceptó una línea suelta agregada a un asiento ya confirmado.

## Consecuencias

- El saldo se puede reconstruir en cualquier momento.
- Una cuenta con muchas transferencias simultáneas las procesa de una en una. Medido con k6: unas 190 por segundo ([resultados](../carga.md)).
- El ledger crece sin límite. Particionarlo queda fuera de esta versión.

**Se revisa si** una cuenta necesita más transferencias por segundo de las que admite una sola fila bloqueada.
