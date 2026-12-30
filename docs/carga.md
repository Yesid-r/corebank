# Prueba de carga

Mide cuántas transferencias por segundo atiende la API, y comprueba que el dinero siga completo al terminar. El código está en [`load/transfers.js`](../load/transfers.js).

## Resultado

Medido el 2026-12-30, en una máquina virtual con 4 núcleos Xeon de 2,3 GHz y 15 GB de memoria, Linux, Java 25 y PostgreSQL 18. La API, la base de datos, RabbitMQ, Keycloak y k6 comparten esa máquina: los números sirven para comparar, no para prometer capacidad en producción.

**Repartidas** mueve dinero entre 200 cuentas. **Una cuenta** saca todas las transferencias de la misma. "Sin enviar" cuenta las que k6 no alcanzó a pedir porque ya tenía 400 esperando respuesta.

| Escenario | Pedidas por segundo | Completadas por segundo | Mediana | p95 | p99 | Errores | Sin enviar |
|---|---|---|---|---|---|---|---|
| Repartidas | 200 | 200 | 9 ms | 41 ms | 64 ms | 0 | 0 |
| Repartidas | 400 | 383 | 877 ms | 1.126 ms | 1.178 ms | 0 | 349 |
| Repartidas | 800 | 349 | 1.152 ms | 1.347 ms | 1.384 ms | 0 | 9.028 |
| Una cuenta | 100 | 100 | 10 ms | 19 ms | 31 ms | 0 | 0 |
| Una cuenta | 200 | 194 | 1.295 ms | 1.763 ms | 1.823 ms | 0 | 129 |
| Una cuenta | 400 | 182 | 2.323 ms | 2.779 ms | 2.866 ms | 0 | 4.362 |

La primera carga de cada escenario duró 60 segundos; las demás, 20. En todas, el total de dinero fue el mismo y la conciliación no encontró diferencias.

## Qué significa

**El límite está cerca de 380 transferencias por segundo repartidas, y de 190 en una sola cuenta.** Pasado el límite no se atienden más: solo se espera más. Por eso la mediana salta de 9 ms a casi un segundo.

**Repartidas: falta procesador.** Con 400 por segundo quedaba libre cerca del 10 %.

**Una cuenta: falta turno.** Quedaba procesador libre, pero casi todas las conexiones esperaban la misma fila. Cada transferencia retiene la cuenta unos 5 ms, así que caben unas 190 por segundo. Más máquinas no lo arreglan.

**Un pool de conexiones más grande no ayuda.** Se repitió la carga de 400 y 200:

| Conexiones | Repartidas | Una cuenta |
|---|---|---|
| 8 | 333 por segundo | 187 por segundo |
| 15 | 383 por segundo | 194 por segundo |
| 30 | 373 por segundo | 195 por segundo |

Se queda en 15. Un junior suele subir el pool cuando la API está lenta; si lo que falta es procesador o turno, solo mueve la fila de la API a la base de datos.

**ADR-002 se mantiene.** Ninguna cuenta de una persona recibe 190 transferencias por segundo. Una cuenta que sí las reciba, como la de un comercio grande, necesitaría dividir su saldo en varias filas.

## Por qué la carga llega a ritmo fijo

Lo obvio es simular 100 usuarios que piden, esperan y vuelven a pedir. Si la API se atrasa, esos usuarios también, y le mandan menos trabajo justo cuando peor está: el resultado se ve bien porque la prueba dejó de exigir. Los clientes reales no se coordinan con la API. Aquí llegan las mismas transferencias por segundo pase lo que pase, y las que no se pudieron enviar se cuentan.

## Cómo repetirla

Usa una base de datos vacía y aparte, para no mezclarla con tus datos. Necesita `.env` y [k6](https://grafana.com/docs/k6/latest/set-up/install-k6/).

```bash
docker compose stop                       # libera los puertos; tus datos se conservan
docker compose -p corebank-carga up -d
```

Inicia la API como indica el [README](../README.md) y, en otra terminal:

```bash
DEMO_USERS_PASSWORD=tu-clave-de-usuarios k6 run -e SPREAD_RATE=200 -e SINGLE_RATE=100 load/transfers.js
```

En PowerShell define antes la variable: `$env:DEMO_USERS_PASSWORD="tu-clave-de-usuarios"`. Dura unos tres minutos. Para repetirla hay que vaciar la base de datos, así que al terminar:

```bash
docker compose -p corebank-carga down -v  # borra solo los datos de la prueba
docker compose start
```
