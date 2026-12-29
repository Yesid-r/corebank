# ADR-004: Idempotencia dentro de la misma transacción

**Estado:** aceptado · **Fecha:** 28 de diciembre de 2026 · **Decide:** Dairo

## Contexto

Si la respuesta se pierde, el cliente no sabe si el dinero se movió y vuelve a intentar. Ese reintento no puede mover el dinero otra vez.

## Opciones

| Opción | A favor | En contra |
|---|---|---|
| Consultar si existe y luego insertar | Intuitivo | Dos solicitudes simultáneas pasan ambas la consulta |
| Clave en Redis | Rápido | Redis y PostgreSQL pueden discrepar tras una caída |
| Estado `IN_PROGRESS` en otra transacción | Sirve para procesos largos | Una caída deja claves huérfanas que hay que limpiar |
| **Insertar la clave en la transacción del dinero** | Se confirman o se revierten juntas | El duplicado simultáneo espera al original |

## Decisión

```sql
INSERT INTO idempotency_record (customer_id, idem_key, fingerprint)
VALUES (:cliente, :clave, :huella)
ON CONFLICT DO NOTHING;
```

| Resultado | Significado | Respuesta |
|---|---|---|
| 1 fila | Solicitud nueva | Continuar |
| 0 filas y la misma huella | Reintento | Resultado original |
| 0 filas y otra huella | Clave reutilizada | 422 |
| Se agota `lock_timeout` | La original sigue en curso | 409 |

Al terminar, la misma transacción guarda en el registro el identificador de la transferencia.

No se necesita `IN_PROGRESS` porque PostgreSQL hace esperar al segundo `INSERT` hasta que termine el primero. En el experimento con PostgreSQL 16.16, si el primero confirma, el segundo lee su resultado; si revierte, el segundo continúa como nuevo; y si la espera supera el límite, falla con `55P03`.

## Consecuencias

- Una caída a mitad de camino no deja claves huérfanas.
- El 409 y el 503 comparten el error `55P03`. El código debe saber en qué paso ocurrió.
- El patrón solo sirve mientras el trabajo sea corto y quepa en una transacción.

**Se revisa si** una transferencia llega a depender de un sistema externo.

## Fuentes

- [Borrador del IETF sobre Idempotency-Key, versión 09](https://www.ietf.org/archive/id/draft-ietf-httpapi-idempotency-key-header-09.html). Define los códigos 400, 409 y 422. Es un borrador y todavía puede cambiar.
