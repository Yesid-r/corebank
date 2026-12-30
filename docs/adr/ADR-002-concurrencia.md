# ADR-002: Bloquear las cuentas en orden y debitar con condición

**Estado:** aceptado · **Fecha:** 28 de diciembre de 2026 · **Decide:** Dairo

## Contexto

Dos transferencias simultáneas pueden leer el mismo saldo y gastar el mismo dinero. Dos transferencias cruzadas (A→B y B→A) pueden bloquearse entre sí.

## Opciones

| Opción | A favor | En contra |
|---|---|---|
| Versión optimista | Sin esperas cuando hay poca disputa | En cuentas activas, muchos reintentos |
| `SERIALIZABLE` | La base detecta las anomalías | Toda transacción debe poder reintentarse |
| Solo `UPDATE` condicionado | Mínimo y correcto para el saldo | No fija el orden ni revisa el estado de la cuenta |
| **Bloqueo en orden y débito condicionado** | Predecible; saldo y estado se leen ya protegidos | Las transferencias de una misma cuenta hacen fila |

## Decisión

Read Committed, bloqueando siempre primero la cuenta de menor identificador:

```sql
SELECT a.account_id, a.status, b.balance
FROM account a JOIN account_balance b USING (account_id)
WHERE a.account_id IN (:origen, :destino)
ORDER BY a.account_id
FOR NO KEY UPDATE OF a, b;

UPDATE account_balance
SET balance = balance - :monto, version = version + 1
WHERE account_id = :origen AND balance >= :monto;  -- 0 filas: fondos insuficientes
```

La espera máxima por un bloqueo (`lock_timeout`) se configura en el pool de conexiones, no en cada consulta.

Con la fila bloqueada, la condición del `UPDATE` parece redundante. Se conserva, junto con `CHECK (balance >= 0)`, porque protege el dinero si alguien escribe otro camino y olvida el bloqueo.

Se usa `FOR NO KEY UPDATE` y no `FOR UPDATE` porque insertar una línea con llave foránea a la cuenta necesita un bloqueo `KEY SHARE`, que `FOR UPDATE` impediría desde otras transacciones.

## Evidencia

Experimento previo al código, en PostgreSQL 16.16 y con saldo inicial de 100 por cuenta. La aplicación repite estas comprobaciones en `ExecuteTransferIntegrationTest`.

| Prueba | Resultado |
|---|---|
| Dos débitos de 80 leyendo y luego escribiendo | Ambos "exitosos" y saldo 20: se gastaron 160 teniendo 100 |
| Dos débitos de 80 condicionados | Uno modifica 1 fila, el otro 0; saldo 20 |
| Transferencias cruzadas sin orden | `deadlock detected` |
| 2.000 transferencias cruzadas en orden, 10 clientes | 0 fallos; el total sigue en 200 |
| Bloquear la cuenta mientras una transferencia espera | La transferencia ve `BLOCKED` al obtener la fila |
| Insertar una línea con la cuenta bloqueada por otra transacción | Pasa con `NO KEY UPDATE`; espera con `FOR UPDATE` |

## Consecuencias

- Todo código que cambie saldos debe respetar el mismo orden.
- El orden elimina los deadlocks entre transferencias, pero se conserva el reintento por si aparecen en otros caminos.
- El estado del **cliente** se lee sin bloqueo: bloquearlo afecta a las transferencias que comiencen después.

**Medido con k6:** una sola cuenta atiende unas 190 transferencias por segundo en el equipo de prueba ([resultados](../carga.md)). Alcanza para una persona. Se revisa si una cuenta se acerca a ese ritmo.

## Fuentes

- [PostgreSQL: aislamiento de transacciones](https://www.postgresql.org/docs/current/transaction-iso.html)
- [PostgreSQL: bloqueos explícitos](https://www.postgresql.org/docs/current/explicit-locking.html)
