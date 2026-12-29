# Mapa de la serie de videos

CoreBank 360 · v2 · 28 de diciembre de 2026

Diez episodios de unos 10 minutos. Cada uno parte de un fallo visible y termina en código del proyecto.

## Estructura de cada episodio

| Minuto | Contenido |
|---|---|
| 0:00–0:45 | El fallo: qué se rompe y cuánto dinero cuesta |
| 0:45–2:30 | La solución junior y por qué parece correcta |
| 2:30–5:30 | El concepto, animado |
| 5:30–8:00 | La solución senior en el código real |
| 8:00–9:15 | Qué se sacrifica y cuándo se elegiría otra cosa |
| 9:15–10:00 | La pregunta de entrevista y su respuesta |

## Episodios

| # | Título de trabajo | Junior | Senior | Debe saber | Código y animación | Origen |
|---|---|---|---|---|---|---|
| 1 | El saldo no es un número | Guarda una columna `balance` y la edita | Guarda la historia y deriva el saldo | Partida doble, proyecciones, inmutabilidad | Trigger de equilibrio; una balanza que rechaza 49.99 | ADR-001 |
| 2 | Cómo gastar 160 teniendo 100 | Lee, resta en Java y escribe | Debita con condición y revisa las filas afectadas | Lost update, Read Committed, MVCC | `UPDATE … AND balance >= :monto`; dos líneas de tiempo que se cruzan | ADR-002 |
| 3 | El abrazo mortal | Bloquea origen y luego destino | Bloquea siempre en el mismo orden | Deadlocks, tipos de bloqueo, `lock_timeout` | `ORDER BY … FOR NO KEY UPDATE`; dos cuentas que se esperan | ADR-002 |
| 4 | Pagaste dos veces por un timeout | Desactiva el botón de enviar | Hace idempotente la operación | Entrega repetida, huella, 409 y 422 | `ON CONFLICT DO NOTHING`; una respuesta que se pierde | ADR-004 |
| 5 | Dinero sin errores de redondeo | Usa `double` | Modela `Money` y rechaza lo ambiguo | Coma flotante, escala, objetos de valor | `record Money`; centavos que se pierden al sumar | RN-01 |
| 6 | No, no necesitas microservicios | Un servicio por entidad | Un monolito con límites que se verifican | Acoplamiento, transacciones distribuidas, hexagonal | Scaffold de Bancolombia y regla de ArchUnit; una transacción que se parte en dos | ADR-005 |
| 7 | WebFlux no hará más rápida tu base | Agrega WebFlux y espera más velocidad | Sabe qué mejora y qué no, y cuida la cadena reactiva | Event loop, contrapresión, contexto de Reactor, pool de conexiones | `UnitOfWork` reactivo; un `Mono` que nadie ejecuta y una autopista que llega a un peaje | ADR-003 |
| 8 | El evento que nunca llegó | Guarda y luego publica | Guarda el evento en la misma transacción | Escritura doble, Outbox, `eventId` estable, al menos una vez, DLQ | Publicador con `SKIP LOCKED`; una caída entre dos pasos | Arquitectura |
| 9 | Cambié un id y vi tu cuenta | Comprueba que haya sesión | Comprueba que la cuenta sea tuya | Autenticación y autorización, IDOR, 404 y 403 | Prueba negativa por cuenta; una URL que cambia | RN-03 |
| 10 | ¿Qué saldo tenías el martes? | Usa `created_at` para todo | Separa cuándo ocurrió y cuándo se supo | Modelo bitemporal, reversos, conciliación | Consulta con dos fechas; dos ejes de tiempo | RN-09 |

## Material listo hoy

Los episodios 2, 3 y 4 ya tienen un fallo o comportamiento reproducido en PostgreSQL. Los resultados están en los ADR 002 y 004. A todos les falta el código Java definitivo, que llega en los pasos 2 y 3 del plan.

## Qué guardar mientras se construye

1. La versión junior y la prueba que la hace fallar, en una carpeta de ejemplos separada del código principal.
2. La salida real de la prueba antes y después.
3. Un número por episodio: dinero perdido, tiempo de espera o transferencias por segundo.
