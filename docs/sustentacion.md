# Sustentación

Guía para presentar CoreBank 360 en unos 20 minutos y responder lo que suelen preguntar.

## Antes de empezar

1. Levanta los servicios, la API, los datos y la página como indica el [README](../README.md).
2. Abre dos ventanas del navegador, una de ellas privada: Ana en una y Luis en la otra.
3. Deja listas dos terminales: una en la raíz del proyecto y otra en `ejemplos`.

## Demostración

| Minuto | Qué se hace | Qué se dice |
|---|---|---|
| 0–2 | Mostrar las cuentas de Ana y de Luis | El problema: mover dinero sin crearlo, perderlo ni moverlo dos veces |
| 2–5 | Ana transfiere a Luis. Señalar `L*** P***` y hacer doble clic en Transferir | Una sola transferencia. La protege la clave, no el botón |
| 5–8 | `./gradlew test --tests '*Episodio02*'` en `ejemplos` | El junior entrega 160 con 100. El senior pone la condición dentro del `UPDATE` |
| 8–11 | Detener RabbitMQ con `docker compose stop rabbitmq`, transferir y volver a iniciarlo con `docker compose start rabbitmq` | Las transferencias siguen. El evento espera en la base de datos y sale después |
| 11–14 | Alterar un saldo a mano y conciliar, con los comandos de abajo | La conciliación avisa y no corrige: el error debe investigarse |
| 14–18 | Abrir el [incidente 001](incidentes/001-cuenta-muy-activa.md) | Una cuenta frenó a todas. Qué métrica lo mostró y por qué no servía subir el pool |
| 18–20 | Abrir la tabla "En producción sería distinto" | Conocer los límites de lo que se construyó |

Para el minuto 11, con el `TOKEN` de `operador` que explica el README:

```bash
docker compose exec postgres psql -U corebank_owner -d corebank -c \
  "UPDATE account_balance SET balance = balance + 1 WHERE account_id = (SELECT min(account_id::text)::uuid FROM account)"
curl -s -X POST http://localhost:8080/api/v1/reconciliations -H "Authorization: Bearer $TOKEN"
```

Al terminar, repite el `UPDATE` con `- 1`. La diferencia queda abierta hasta que alguien la explique, y eso también vale la pena mostrarlo.

## Las decisiones, en una respuesta

**¿Por qué un ledger, si ya hay un saldo?** ([ADR-001](adr/ADR-001-ledger-y-saldo.md))
El saldo dice cuánto hay; el ledger dice por qué. El saldo se guarda aparte solo para leerlo rápido, y cambia en la misma transacción. Se sacrifica escribir más filas por transferencia.

**¿Cómo evitas gastar dos veces el mismo dinero?** ([ADR-002](adr/ADR-002-concurrencia.md))
Se bloquean las dos cuentas siempre en el mismo orden y se debita solo si alcanza. El orden evita deadlocks. Se sacrifica paralelismo en una misma cuenta: unas 190 transferencias por segundo en el equipo de prueba.

**¿Por qué WebFlux?** ([ADR-003](adr/ADR-003-webflux-r2dbc.md))
Porque atiende muchas esperas con pocos hilos. No hace más rápida la base de datos, y la carga mostró que el límite está en el procesador y en los bloqueos. Con Java 25, hilos virtuales y JDBC habrían dado un código más simple; elegir WebFlux aquí fue también una decisión de aprendizaje.

**¿Qué pasa si se pierde la respuesta?** ([ADR-004](adr/ADR-004-idempotencia.md))
El cliente repite con la misma clave y recibe el resultado original. La clave se guarda en la misma transacción que el dinero, así que no puede quedar una sin el otro.

**¿Por qué no microservicios?** ([ADR-005](adr/ADR-005-scaffold.md))
Porque una transferencia necesita una sola transacción. Los límites entre módulos existen y una prueba los vigila; separarlos después es posible, unirlos es más difícil.

**¿Por qué dos tipos de identificador?** ([ADR-006](adr/ADR-006-identificadores.md))
UUIDv7 para lo que sale de la API, porque no revela cuántos hay y se inserta en orden. BIGINT para las líneas del ledger, que nunca salen y son la tabla que más crece.

**¿Por qué no publicar el evento directamente?** ([ADR-007](adr/ADR-007-outbox.md))
Porque guardar y publicar son dos pasos, y algo puede fallar entre ellos. El evento se guarda con la transferencia y otro proceso lo publica. Puede llegar dos veces, y quien lo recibe ignora el repetido.

## Preguntas difíciles

**¿Y si alguien cambia un saldo directamente en la base de datos?** La conciliación lo detecta, como en la demostración. El usuario de la API no puede modificar ni borrar el ledger, pero el dueño de la base de datos sí: en producción su acceso se controla y se audita aparte.

**¿Exactamente una vez?** No existe entre dos sistemas. Hay entrega al menos una vez y un consumidor que reconoce los repetidos. El efecto ocurre una vez.

**¿Qué pasa si PostgreSQL se cae?** La API deja de transferir. Se prefiere no atender antes que atender mal. Lo confirmado no se pierde si el disco sobrevive; por eso en producción hace falta una réplica.

**¿Cómo sabes que las pruebas sirven?** Se modifica el código a propósito y se revisa que alguna prueba falle. En los casos de uso, las pruebas detectaron todas las modificaciones.

**¿Qué fue lo más difícil?** Lo que no se ve en el camino feliz: un reloj que retrocede, un índice que existía y no se usaba, y una cuenta que dejaba sin conexiones a las demás. Las tres salieron de probar o medir, no de leer el código.

## En producción sería distinto

| Aquí | En producción |
|---|---|
| Una instancia de PostgreSQL | Réplica síncrona, copias de seguridad y restauraciones ensayadas |
| Contraseñas en `.env` | Un gestor de secretos, con rotación |
| Keycloak en modo de desarrollo | Con TLS, base de datos propia y segundo factor para operadores |
| La API publica los eventos | Igual al comienzo. Con mucho volumen, lectura de los cambios de la base de datos |
| Límite de 4 transferencias por cuenta en cada copia | Además, un límite por cliente en la entrada |
| La conciliación suma todo el ledger | Parte del último saldo conciliado, y además compara con sistemas externos |
| Un operador reversa solo | Una persona lo pide y otra lo aprueba |
| Solo pesos, dentro del mismo banco | Otras monedas, y transferencias a otros bancos que tardan y pueden devolverse |
| Datos ficticios | Ley 1581 de protección de datos, retención y controles contra el fraude |
