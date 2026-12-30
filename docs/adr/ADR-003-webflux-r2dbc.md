# ADR-003: Spring WebFlux y R2DBC

**Estado:** aceptado · **Fecha:** 28 de diciembre de 2026 · **Decide:** Dairo

## Contexto

La operación central es una transacción corta contra una sola base de datos. Tanto el modelo reactivo como el secuencial pueden resolverla. Hay que elegir uno y no mezclarlos.

## Opciones

| Opción | A favor | En contra |
|---|---|---|
| MVC, JDBC e hilos virtuales | Código secuencial y transacciones fáciles de seguir | No practica programación reactiva |
| **WebFlux y R2DBC** | Pocos hilos atienden muchas conexiones; contrapresión; práctica reactiva de extremo a extremo | Transacciones, depuración y pruebas más difíciles; una llamada bloqueante olvidada afecta a todas las solicitudes |

## Decisión

WebFlux y R2DBC en toda la aplicación. El scaffold elegido en el [ADR-005](ADR-005-scaffold.md) lo soporta con `--type=reactive`.

WebFlux no acelera PostgreSQL. El límite sigue siendo el número de conexiones y las filas bloqueadas. Lo que aporta es no retener un hilo mientras se espera.

## Reglas para no perder dinero con código reactivo

| Regla | Qué pasa si se ignora |
|---|---|
| Nunca llamar a `block()` ni a una API bloqueante | Se detiene un hilo compartido y se frenan solicitudes ajenas. BlockHound lo detectará en las pruebas |
| Todo `Mono` forma parte de la cadena que se devuelve | Un `Mono` al que nadie se suscribe no se ejecuta: el asiento nunca se escribe y no hay error |
| Dentro de la transacción, los pasos van en secuencia con `then` o `flatMap` | La transacción usa una sola conexión; el paralelismo no ayuda y vuelve incierto el orden de los bloqueos |
| La transacción viaja en el contexto de Reactor, no en un `ThreadLocal` | Un `subscribe()` manual queda fuera de la transacción |
| El reintento envuelve a la transacción, no al revés | Se reintentaría dentro de una transacción que ya falló |
| Si el cliente se desconecta, la cadena se cancela y la transacción se revierte | El cliente puede no saber qué pasó; reintenta con la misma clave ([ADR-004](ADR-004-idempotencia.md)) |

## El límite transaccional en código

El puerto vive en el dominio y no conoce Spring:

```java
public interface UnitOfWork {
    <T> Mono<T> execute(Supplier<Mono<T>> work);
}
```

El adaptador, en `r2dbc-postgresql`, envuelve la transacción con el reintento y no al revés:

```java
return Mono.defer(work)
        .as(transaction::transactional)
        .retryWhen(Retry.max(MAX_RETRIES)
                .filter(PostgresErrors::isDeadlock)
                .onRetryExhaustedThrow((spec, signal) -> signal.failure()));
```

El código completo está en `ReactiveUnitOfWork`.

## Consecuencias

- Las migraciones con Flyway usan JDBC, que es bloqueante. Se ejecutan en un contenedor aparte antes de iniciar la API. Así la API no lleva JDBC y su usuario de base de datos no puede cambiar el esquema.
- Las pruebas usan `StepVerifier` y Testcontainers.
- La [prueba de carga](../carga.md) muestra que el límite está en el procesador y en el bloqueo de cada cuenta, no en los hilos. No se comparó con MVC, así que no se afirma que WebFlux sea más rápido.

**Se revisa si** aparece una dependencia que solo existe en versión bloqueante.
