# Incidente 001: una cuenta muy activa frena a todas las demás

Provocado a propósito el 2026-12-30 en el laboratorio. Este documento busca causas, no culpables.

## Resumen

Una sola cuenta recibió 400 transferencias por segundo, más del doble de lo que puede procesar. Mientras duró, quienes usaban **otras** cuentas también esperaron unos 2,4 segundos por transferencia, cuando lo normal son 9 milisegundos. No se perdió dinero y ninguna transferencia quedó a medias.

La causa fue que las transferencias en espera ocupaban todas las conexiones a la base de datos. Ahora cada cuenta puede usar como máximo 4 a la vez.

## Qué se vio

20 transferencias por segundo entre cuentas normales, con la cuenta muy activa trabajando al mismo tiempo:

| Cuentas normales | Mediana | p95 | p99 |
|---|---|---|---|
| Antes del arreglo | 2.412 ms | 2.732 ms | 2.850 ms |
| Después del arreglo | 12 ms | 30 ms | 40 ms |

## Línea de tiempo

Métricas del pool de conexiones, una muestra cada 5 segundos:

| Hora UTC | `r2dbc.pool.acquired` | `r2dbc.pool.pending` | Qué pasaba |
|---|---|---|---|
| 15:30:25 | 8 | 0 | Tráfico normal |
| 15:30:35 | 15 de 15 | 424 | Empieza la cuenta muy activa; nadie más consigue conexión |
| 15:30:50 | 15 de 15 | 438 | La fila no baja |
| 15:30:55 | 6 | 0 | Termina la carga; se recupera sola |

## Diagnóstico

1. **¿Falta procesador?** No es lo que frena: en las pruebas con una sola cuenta activa quedó libre entre el 22 % y el 55 %.
2. **¿Faltan conexiones?** Sí: las 15 ocupadas y más de 400 solicitudes en fila.
3. **¿Qué hacen esas conexiones?** Casi nada. En `pg_stat_activity`, casi todas esperaban el bloqueo de la misma fila:

```sql
SELECT wait_event, state, count(*) FROM pg_stat_activity
WHERE usename = 'corebank_api' GROUP BY 1, 2 ORDER BY 3 DESC;
```

PostgreSQL atiende una cuenta de una en una, y eso es correcto: protege el saldo. El error era que las demás esperaran **adentro**, cada una con una conexión que otra persona necesitaba.

## Lo que no servía

| Idea | Por qué no |
|---|---|
| Subir el pool de 15 a 30 | Se midió: la cuenta activa ocupa las 30 |
| Quitar el bloqueo | Permitiría gastar dos veces el mismo dinero |
| Agregar otra copia de la API | Trae más conexiones, que esperan la misma fila |

## Arreglo

`AccountTurns` deja pasar hasta 4 transferencias por cuenta, sea la que paga o la que recibe. Las demás esperan **antes** de pedir la conexión, sin ocupar un hilo. Si en 5 segundos no llega su turno, la API responde 503 con `Retry-After`, y el cliente puede repetir sin riesgo con la misma clave.

Es como un banco con 15 cajas: antes, quienes esperaban la misma firma ocupaban las 15. Ahora ocupan 4.

**El costo:** quien usa la cuenta muy activa sigue esperando, unos 2,7 segundos en esta prueba, y la cuenta completa cerca de 160 transferencias por segundo en vez de 171. Se prefiere que espere quien causa el exceso y no todos.

## Dos intentos que no quedaron bien

El arreglo tardó tres versiones. Las dos primeras pasaban por buenas hasta que se probaron mejor:

1. **Reintentar cada 20 ms hasta tener turno.** Quien llegaba tarde podía adelantarse a quien llevaba segundos esperando, y algunas transferencias nunca pasaban. Se vio con 200 transferencias cruzadas en un computador ocupado.
2. **Una sola fila, sin que nadie se adelante.** Era justo, pero quien esperaba para pagarle a la cuenta ocupada también detenía sus otras transferencias. Las cuentas normales volvieron a esperar 2.230 ms, casi lo mismo que en el incidente.
3. **Una fila por cada cuenta llena.** Se respeta el orden de llegada solo donde hay fila. Es la que quedó.

La lección: un límite necesita también decidir **en qué orden** pasan los que esperan, y cada cambio se mide de nuevo con la misma carga.

**Lo que falta:** el límite es por copia de la API. Con cuatro copias, una cuenta ocuparía hasta 16 conexiones en total, 4 en cada una. Los reversos no pasan por este límite porque los hace un operador, de uno en uno.

## Alerta recomendada

Avisar si `r2dbc.pool.pending` pasa de 0 durante un minuto. La métrica ya sale con el perfil `telemetry`. En este incidente habría avisado antes de que alguien se quejara.

## Cómo repetirlo

Con los pasos de la [prueba de carga](../carga.md), los dos escenarios a la vez:

```bash
k6 run -e TOGETHER=1 -e SPREAD_RATE=20 -e SINGLE_RATE=400 load/transfers.js
```
