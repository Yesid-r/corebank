# ADR-007: Outbox para publicar eventos

**Estado:** aceptado · **Fecha:** 30 de diciembre de 2026

## Contexto

Cuando una transferencia termina, otras partes del sistema deben enterarse por RabbitMQ. PostgreSQL y RabbitMQ no comparten transacción, así que escribir en los dos puede quedar a medias.

| Opción | Qué puede salir mal |
|---|---|
| Publicar antes del `COMMIT` | La transacción falla y se anunció una transferencia que no existe |
| Publicar después del `COMMIT` | El proceso cae en medio y nadie se entera |
| Transacción distribuida (XA) | RabbitMQ no participa en transacciones XA |
| Leer el registro de cambios de PostgreSQL (Debezium) | Funciona muy bien, pero agrega otra plataforma que operar |
| **Outbox** | El evento puede llegar repetido |

## Decisión

El evento se guarda en `outbox_event` dentro de la transacción de la transferencia. Otro proceso lee los pendientes, los publica y los marca.

- **Reserva:** `FOR UPDATE SKIP LOCKED`. Dos copias de la API toman lotes distintos sin esperarse.
- **Confirmación:** se marca solo lo que RabbitMQ guardó en una cola (`publisher confirms` y `mandatory`).
- **Una sola transacción** para reservar, publicar y marcar. Si el proceso cae, PostgreSQL libera la reserva sin código adicional.

La alternativa a la última es guardar quién reservó y hasta cuándo. Evita tener una transacción abierta mientras responde RabbitMQ, pero exige recuperar reservas abandonadas. Con lotes de 100 y un límite de 3 segundos no compensa.

## Consecuencias

- La entrega es **al menos una vez**. Quien consume debe reconocer los repetidos por `eventId`.
- El orden no está garantizado.
- La publicación tarda hasta un segundo, lo que dura la espera entre revisiones.
- Los eventos publicados se acumulan en la tabla. El índice parcial solo contiene los pendientes, así que publicar no se vuelve más lento. Borrar los antiguos es una tarea de operación pendiente.

## Cuándo cambiarla

Con miles de eventos por segundo, o varios servicios con su propio Outbox, conviene evaluar Debezium.
