# Backlog

Estados: `hecho`, `siguiente`, `pendiente`, `opcional`. Cada historia tiene su rama `feature/CB-xxx-nombre`.

Una historia está hecha cuando sus criterios tienen una prueba automática, las pruebas del proyecto pasan, las decisiones están documentadas y quedó integrada en `develop`.

## Versiones

| Versión | Qué se puede demostrar | Historias |
|---|---|---|
| 0.1.0 | El dinero se mueve sin perderse, aun con concurrencia | CB-001 a CB-004 |
| 0.2.0 | Una API segura que un cliente puede usar | CB-005 a CB-009 |
| 0.3.0 | Eventos, conciliación y reversos | CB-010 a CB-013 |
| 0.4.0 | Rendimiento medido y diagnóstico | CB-014 a CB-016 |
| 1.0.0 | Demostración completa y sustentación | CB-017 a CB-019 |

## Historias

| ID | Historia | Prioridad | Depende de | Episodio | Estado |
|---|---|---|---|---|---|
| CB-001 | Estructura con el scaffold y reglas de arquitectura | P0 | | 6 | hecho |
| CB-002 | Modelo de dominio | P0 | 001 | 1, 5 | hecho |
| CB-003 | Esquema de PostgreSQL y permisos | P0 | 001 | 1 | hecho |
| CB-004 | Transferencia atómica e idempotente | P0 | 002, 003 | 2, 3, 4 | hecho |
| CB-005 | Registrar clientes y abrir cuentas | P1 | 004 | 1 | hecho |
| CB-006 | API REST de clientes, cuentas y transferencias | P1 | 005 | 4 | siguiente |
| CB-007 | Seguridad con Keycloak | P1 | 006 | 9 | pendiente |
| CB-008 | Consultar saldo y movimientos | P1 | 006 | | pendiente |
| CB-009 | Trazas, métricas y llamadas bloqueantes en la API | P1 | 006 | 7 | pendiente |
| CB-010 | Publicar eventos desde Outbox | P1 | 004 | 8 | pendiente |
| CB-011 | Consumir eventos sin repetir efectos, con DLQ | P1 | 010 | 8 | pendiente |
| CB-012 | Saldo histórico y reversos | P1 | 008 | 10 | pendiente |
| CB-013 | Conciliación | P1 | 004 | 10 | pendiente |
| CB-014 | Pruebas de carga con k6 | P1 | 007 | 7 | pendiente |
| CB-015 | Análisis de consultas con EXPLAIN | P1 | 014 | | pendiente |
| CB-016 | Incidente simulado y postmortem | P1 | 014 | | pendiente |
| CB-017 | Interfaz mínima en Angular | P2 | 007, 008 | | pendiente |
| CB-018 | Ejemplos junior para los videos | P2 | 004 | todos | pendiente |
| CB-019 | Demostración y sustentación | P2 | 016 | | pendiente |
| CB-020 | Consulta de documentación con Spring AI, solo lectura | | 019 | | opcional |

## Criterios de aceptación

### 0.1.0

**CB-001 Estructura**
- `validateStructure` pasa.
- Una dependencia prohibida entre paquetes de negocio hace fallar una prueba.

**CB-002 Dominio**
- Un importe con tres decimales se rechaza.
- No se puede construir un asiento desequilibrado.
- El dominio no depende de Spring ni de PostgreSQL.

**CB-003 Esquema**
- Las migraciones se aplican desde cero.
- El usuario de la API no puede modificar ni borrar el ledger.
- Un asiento de 50.00 contra 49.99 falla en el `COMMIT`.

**CB-004 Transferencia**
- 20 débitos simultáneos sobre un saldo que alcanza para uno: uno se completa.
- 20 solicitudes simultáneas con la misma clave: un solo asiento.
- 200 transferencias cruzadas: ningún deadlock y el total no cambia.
- Un fallo en cualquiera de las escrituras no deja rastro.

### 0.2.0

**CB-005 Clientes y cuentas**
- Abrir una cuenta con fondos crea un asiento `OPENING` contra Fondeo.
- El saldo reconstruido desde el ledger coincide con el operativo.
- Si algo falla, no queda una cuenta a medias.
- 15 aperturas simultáneas con la misma clave crean una sola cuenta.
- La misma persona no se registra dos veces, ni al mismo tiempo.

**CB-006 API**
- Cada resultado devuelve el código HTTP de `business-rules.md`.
- Los errores usan Problem Details (RFC 9457) y no muestran detalles internos.
- El contrato OpenAPI está publicado y una prueba lo comprueba.

**CB-007 Seguridad**
- Sin token, vencido, de otro emisor o para otra API: 401.
- Un cliente que usa la cuenta de otro recibe 404, idéntico al de una cuenta inexistente.
- Los números de documento y los tokens no aparecen en los logs.

**CB-008 Saldo y movimientos**
- La paginación usa cursor, no `OFFSET`, y no repite ni salta movimientos si llegan nuevos.
- Solo el titular ve su cuenta.

**CB-009 Observabilidad**
- BlockHound, que ya vigila las transferencias, cubre también la API.
- Un identificador de correlación sigue la solicitud por los logs, también entre hilos.

### 0.3.0

**CB-010 Publicar eventos**
- El `eventId` publicado es el guardado en Outbox.
- Si RabbitMQ no está, las transferencias siguen y los eventos salen cuando vuelve.
- Dos publicadores a la vez no toman el mismo lote.

**CB-011 Consumir eventos**
- El mismo evento entregado dos veces registra una sola auditoría.
- Un mensaje que falla siempre termina en la DLQ y se puede reprocesar.

**CB-012 Saldo histórico y reversos**
- Un ajuste retroactivo cambia el saldo efectivo, pero no lo que se sabía antes.
- Un asiento se reversa una sola vez, incluso con solicitudes simultáneas.
- Si el destinatario ya no tiene fondos, el reverso se rechaza y queda para revisión.

**CB-013 Conciliación**
- Una diferencia sembrada aparece en el reporte y el saldo no cambia.
- Una transferencia simultánea no crea una diferencia falsa.

### 0.4.0

**CB-014 Carga**
- Hay dos escenarios: cuentas repartidas y una sola cuenta muy activa.
- El reporte incluye p95, p99, errores y transferencias por segundo, con la máquina usada.
- Al terminar, el total de dinero es el mismo.

**CB-015 Consultas**
- Cada consulta frecuente tiene su `EXPLAIN (ANALYZE, BUFFERS)` antes y después.
- Un índice solo se agrega si la medición lo justifica.

**CB-016 Incidente**
- Se provoca una falla, se diagnostica con métricas y se escribe un postmortem sin culpables.

### 1.0.0

**CB-017 Interfaz**
- Se puede iniciar sesión, ver cuentas, transferir y ver el historial.
- Un doble clic no transfiere dos veces.
- Se usa completa con teclado y pasa una revisión automática de accesibilidad.

**CB-018 Ejemplos junior**
- Cada episodio con código tiene la versión junior y la prueba que la hace fallar, fuera del código principal.

**CB-019 Sustentación**
- Un tercero levanta el proyecto siguiendo el README.
- La presentación explica cada ADR y lo que se haría distinto en producción.

### Opcional

**CB-020 Spring AI**
- Máximo 4 horas, solo si 1.0.0 está validada. Sin acceso a datos ni a operaciones financieras.
