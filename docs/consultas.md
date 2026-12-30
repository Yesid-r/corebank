# Consultas medidas

Cada consulta frecuente se revisó con `EXPLAIN (ANALYZE, BUFFERS)` sobre un millón de transferencias ficticias, 10.000 cuentas y una cuenta con 100.000 movimientos. Se midió el 2026-12-30 en la misma máquina de la [prueba de carga](carga.md).

## Resultado

| Consulta | Antes | Después | Qué se hizo |
|---|---|---|---|
| Una página del extracto, a mitad de una historia larga | 145 ms, 210.754 páginas leídas | 0,15 ms, 94 páginas | Cambiar la consulta, no el índice |
| Guardar 100.000 transferencias | 1.069 ms | 241 ms | Quitar dos índices sin uso |
| Bloquear las dos cuentas | 0,1 ms | | Nada |
| Último asiento de cada cuenta | 0,1 ms | | Nada |
| Tomar los eventos pendientes entre un millón | 0,1 ms | | Nada: el índice parcial solo tiene los pendientes |
| Saldo histórico, cuenta normal | 4 ms | | Nada |
| Saldo histórico, cuenta con 100.000 movimientos | 252 ms | | Nada: se probó un índice y no compensa |
| Conciliar todo el ledger | 457 ms | | Nada: corre una vez al día |

Las páginas de PostgreSQL miden 8 KB. Contarlas es más confiable que medir el tiempo, que cambia con la máquina y con lo que ya esté en memoria.

## El extracto: tener el índice no basta

El índice correcto existía desde CB-008: cuenta y número de línea, justo el orden de la página. Aun así, PostgreSQL leía media historia y la ordenaba para devolver 20 filas.

La causa era un `JOIN` para pasar de la cuenta a su cuenta contable:

```sql
FROM ledger_account a JOIN ledger_entry l USING (ledger_account_id)
WHERE a.account_id = :account ...
```

Para el planificador ese `JOIN` podría devolver varias cuentas contables, y las líneas de varias cuentas no salen ordenadas. Entonces ordena, y para ordenar tiene que leer todo. Nosotros sabemos que es una sola, pero la consulta no lo decía. Con una subconsulta sí lo dice, porque solo puede devolver un valor:

```sql
WHERE l.ledger_account_id = (SELECT ledger_account_id FROM ledger_account WHERE account_id = :account) ...
```

**Lo que haría un junior:** agregar otro índice. **Lo que se debe mirar:** si el plan tiene un `Sort` donde el índice ya da el orden. Las pruebas no lo detectaban porque con pocas filas ambas versiones tardan lo mismo.

## Dos índices que solo costaban

`transfer` tenía un índice por cuenta origen y otro por cuenta destino, creados "por si acaso". Ninguna consulta los usa: el extracto sale del ledger. Ocupaban 93 MB y hacían unas cuatro veces más lento guardar cada transferencia. La migración V8 los quita; si algún día hace falta buscar transferencias por cuenta, se agrega el índice de esa consulta.

## El índice que no se agregó

Un índice con el importe y el lado incluidos bajaba el saldo histórico de la cuenta grande de 252 a 148 ms. A cambio crecía de 94 a 147 MB, y toda transferencia lo pagaría. Es una consulta poco frecuente y una cuenta normal tarda 4 ms, así que no compensa.

Si una cuenta llegara a millones de movimientos, el camino es guardar un saldo por mes y sumar solo desde ahí.

## Cómo repetirlo

En una base de datos aparte, `medicion`, para no tocar la tuya. Ocupa cerca de 1 GB:

```bash
docker compose exec postgres createdb -U corebank_owner medicion
docker compose exec postgres sh -c 'pg_dump -s -U corebank_owner corebank | psql -q -U corebank_owner medicion'
docker compose cp database/queries postgres:/tmp/queries
docker compose exec postgres psql -U corebank_owner -d medicion -f /tmp/queries/seed.sql
docker compose exec postgres psql -U corebank_owner -d medicion -f /tmp/queries/measure.sql
docker compose exec postgres dropdb -U corebank_owner medicion
```

Ejecuta la medición dos veces y usa la segunda: en la primera los datos todavía vienen del disco.
