# ADR-005: Scaffold Clean Architecture de Bancolombia

**Estado:** aceptado · **Fecha:** 28 de diciembre de 2026 · **Decide:** Dairo

## Contexto

El proyecto necesita límites entre capas que se verifiquen solos. El [scaffold de Bancolombia](https://github.com/bancolombia/scaffold-clean-architecture) genera un proyecto Gradle multimódulo con esos límites y además es una referencia real del sector.

## Decisión

Usar el plugin `co.com.bancolombia.cleanArchitecture` 5.5.1 en modo reactivo, con Java 25 y sin Lombok, porque los `record` cubren lo que se necesita. La versión generada trae Spring Boot 4.2.0 y Gradle 9.9.3.

| Módulo | Contenido | Puede depender de |
|---|---|---|
| `domain/model` | Entidades, objetos de valor y puertos (`gateways`) | Nada propio; solo Reactor para los tipos `Mono` y `Flux` |
| `domain/usecase` | Casos de uso | `model` |
| `infrastructure/entry-points` | API, manejador de eventos, publicador programado | `usecase`, `model` |
| `infrastructure/driven-adapters` | R2DBC y RabbitMQ | `model` |
| `applications/app-service` | Arranque, configuración y ensamblaje | Todos |

El scaffold divide **por capa**, no por módulo de negocio. Customers, accounts, transfers, ledger, reconciliation y events serán **paquetes** dentro de `model` y `usecase`. Sus límites se comprobarán con una prueba de ArchUnit propia.

## Comandos

Se ejecutaron en `backend/`, después de crear un `build.gradle` con el plugin. El plugin necesita Gradle 9.4.1 o superior.

```bash
gradle cleanArchitecture --package=co.com.corebank360 --type=reactive --name=corebank360 --lombok=false --java-version=25
./gradlew generateEntryPoint --type=webflux --router=true --authorization=true
./gradlew generateEntryPoint --type=asynceventhandler --tech=rabbitmq
./gradlew generateEntryPoint --type=generic --name=outbox-scheduler
./gradlew generateDrivenAdapter --type=r2dbc
./gradlew generateDrivenAdapter --type=asynceventbus --tech=rabbitmq
./gradlew validateStructure
```

En Windows se usa `.\gradlew`. `ArchitectureTest` guarda rutas absolutas, pero el plugin lo regenera en cada compilación y git lo ignora. Los módulos de API y eventos se generan cuando empieza su historia.

## Qué hay que cambiar del código generado

| Hallazgo | Ajuste |
|---|---|
| `ReactiveEventsGateway` crea un UUID nuevo en cada emisión | Usar el `eventId` guardado en Outbox. Con un UUID nuevo, el consumidor no puede reconocer un duplicado |
| `EventsGateway` publica directamente en RabbitMQ | `ExecuteTransfer` no lo usa. Guarda en Outbox, y solo `PublishOutbox` llama a `EventsGateway` |
| `AuthorizationJwt` valida emisor y `azp`, pero no la audiencia | Agregar un validador de `aud` |
| Casi todas las reglas de `ArchitectureTest` solo escriben una advertencia | Poner las reglas propias en otra prueba que sí falle. El archivo generado pide no modificarlo |
| El pool de R2DBC trae 15 conexiones fijas en el código | Está en la configuración. Se queda en 15: con 8 rinde menos y con 30 no rinde más ([medición](../carga.md)) |

## Consecuencias

- `validateStructure` rechaza dependencias prohibidas entre capas.
- Se depende del ritmo de actualización del plugin. `updateProject` ayuda, pero cambia archivos generados.
- El plugin envía datos de uso a Google Analytics de forma predeterminada. Se desactivó con `analytics=false`.

## Fuentes

- [Requisitos y primeros pasos](https://bancolombia.github.io/scaffold-clean-architecture/docs/getting-started)
- [Reglas de validateStructure](https://bancolombia.github.io/scaffold-clean-architecture/docs/tasks/validate-structure)
