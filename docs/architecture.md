# Arquitectura

CoreBank 360 · v2 · 28 de diciembre de 2026

Un monolito modular con arquitectura hexagonal, una base de datos PostgreSQL y RabbitMQ para lo que ocurre después del `COMMIT`.

Los diagramas están en [corebank360-4+1.drawio](diagramas/corebank360-4+1.drawio), que se abre con draw.io.

| Vista | Pregunta que responde | Página |
|---|---|---|
| Escenarios (+1) | ¿Quién usa el sistema y para qué? | 1 |
| Lógica | ¿Qué conceptos existen y cómo se relacionan? | 2 |
| Procesos | ¿Qué ocurre, en qué orden y dentro de qué transacción? | 3 y 4 |
| Desarrollo | ¿Cómo se divide el código y quién depende de quién? | 5 |
| Física | ¿Dónde se ejecuta cada pieza? | 6 |

## Capas

La estructura es la del scaffold de Bancolombia. Ver [ADR-005](adr/ADR-005-scaffold.md).

| Capa | Módulo del scaffold | Contiene |
|---|---|---|
| Entrada | `infrastructure/entry-points` | `reactive-web`, `async-event-handler`, `outbox-scheduler` |
| Aplicación | `domain/usecase` | Casos de uso, sin Spring |
| Dominio | `domain/model` | Entidades, objetos de valor, invariantes y puertos (`gateways`) |
| Salida | `infrastructure/driven-adapters` | `r2dbc-postgresql`, `async-event-bus` |
| Ensamblaje | `applications/app-service` | Arranque y configuración |

`validateStructure` comprueba las dependencias entre capas.

## Módulos de negocio

Son paquetes dentro de `model` y `usecase`.

| Paquete | Ofrece a los demás | Usa |
|---|---|---|
| customers | Buscar al titular por identidad | |
| accounts | Bloquear cuentas, debitar, acreditar | customers |
| ledger | Registrar asiento, saldo histórico | |
| transfers | Ejecutar y consultar transferencias | customers, accounts, ledger, events |
| reconciliation | Reporte y revisión de diferencias | Solo tablas de accounts y ledger, por SQL |
| events | Guardar y publicar eventos de Outbox | |

Una prueba propia de ArchUnit comprueba estos límites. La conciliación es la única excepción: su adaptador lee ambos lados en una consulta SQL para trabajar sobre una sola fotografía de los datos.

## Secuencia de una transferencia

```mermaid
sequenceDiagram
    participant C as Cliente
    participant T as ExecuteTransfer
    participant DB as PostgreSQL
    participant P as Publicador
    participant R as RabbitMQ
    C->>T: POST /transfers + Idempotency-Key
    T->>T: Validar formato e identidad
    T->>DB: BEGIN
    T->>DB: Verificar que el origen es del cliente
    T->>DB: Insertar clave de idempotencia
    alt La clave ya existía
        T-->>C: Resultado original, o 422 si la huella difiere
    else Clave nueva
        T->>DB: Bloquear ambas cuentas en orden de id
        T->>T: Verificar estados
        T->>DB: Débito condicionado y crédito
        T->>DB: Transferencia, asiento y evento Outbox
        T->>DB: COMMIT
        T-->>C: 201
    end
    P->>DB: BEGIN y reservar eventos pendientes
    P->>R: Publicar y esperar confirmación
    P->>DB: Marcar como publicado y COMMIT
```

Un rechazo de negocio guarda la transferencia `REJECTED` y la clave, sin asiento, y también termina en `COMMIT`.

## Transacciones

- El caso de uso recibe un puerto `UnitOfWork` que abre la transacción reactiva. Así el límite queda visible y la aplicación no depende de Spring. Ver [ADR-003](adr/ADR-003-webflux-r2dbc.md).
- El aislamiento es Read Committed con bloqueos explícitos. Ver [ADR-002](adr/ADR-002-concurrencia.md).
- Ante un deadlock (`40P01`) se reintenta la transacción completa, hasta 3 veces.
- Las transacciones del negocio no llaman a HTTP ni a RabbitMQ. Una llamada lenta retendría los bloqueos de las cuentas.
- El publicador sí espera a RabbitMQ con su transacción abierta, máximo 3 segundos. Solo bloquea filas de Outbox que nadie más necesita.

## Eventos

La garantía es **al menos una vez**. El publicador puede caerse entre publicar y marcar, y entonces publica de nuevo.

- Cada evento lleva un `eventId`. El consumidor lo guarda en `processed_event` en la misma transacción que su efecto.
- `outbox-scheduler` inicia `PublishOutbox` cada cierto tiempo. `ExecuteTransfer` nunca publica en RabbitMQ.
- El publicador toma lotes con `FOR UPDATE SKIP LOCKED`, lo que permite varias instancias.
- Un evento se marca publicado solo si RabbitMQ confirma y alguna cola lo recibió. Si no, queda pendiente y se intenta cada 10 segundos.
- Sin RabbitMQ la API sigue sana. Se vigila con la métrica `corebank.outbox.events{result}`.
- Con varias instancias el orden no está garantizado. Ningún consumidor debe depender de él.
- Un mensaje que falla se intenta 3 veces más, cada 5 segundos. Después queda en `corebank360.deadLetters`, visible en la consola de RabbitMQ.
- Corregida la causa, un operador lo envía otra vez con `POST /api/v1/events/{eventId}/republish`. Sale desde Outbox con el mismo identificador.
- La auditoría (`audit_record`) es el primer consumidor. Solo se puede agregar y leer.

## Seguridad

- Keycloak emite el token; la API valida firma, emisor, audiencia y vencimiento.
- El cliente se obtiene del `sub` del token, nunca del cuerpo de la solicitud.
- Una cuenta ajena responde igual que una inexistente (404), para no revelar cuáles existen.
- Los números de documento y los tokens no se escriben en los logs.

## Tecnología

| Pieza | Elección |
|---|---|
| Estructura | Scaffold Clean Architecture de Bancolombia 5.5.1 |
| Lenguaje | Java 25 y Gradle 9.9.3 |
| Framework | Spring Boot 4.2 con WebFlux y R2DBC |
| Datos | PostgreSQL 18; Flyway en un contenedor aparte |
| Mensajería | RabbitMQ con Reactive Commons, la librería que integra el scaffold |
| Identidad | Spring Security y Keycloak |
| Observabilidad | OpenTelemetry; Grafana en local |
| Pruebas | JUnit, StepVerifier, BlockHound, Testcontainers, ArchUnit, k6 |
| Interfaz | Angular mínimo |

## Decisiones

| ADR | Tema |
|---|---|
| [001](adr/ADR-001-ledger-y-saldo.md) | Ledger como autoridad y saldo como proyección |
| [002](adr/ADR-002-concurrencia.md) | Bloqueos en orden y débito condicionado |
| [003](adr/ADR-003-webflux-r2dbc.md) | WebFlux y R2DBC |
| [004](adr/ADR-004-idempotencia.md) | Idempotencia dentro de la transacción |
| [005](adr/ADR-005-scaffold.md) | Scaffold de Bancolombia |
| [006](adr/ADR-006-identificadores.md) | UUIDv7 y BIGINT |
| [007](adr/ADR-007-outbox.md) | Outbox para publicar eventos |

Las decisiones pequeñas están en la [bitácora](decisiones.md).
