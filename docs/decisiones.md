# Bitácora de decisiones

Decisiones pequeñas, explicadas para alguien que empieza. Las grandes tienen su propio [ADR](adr/).

Cada una responde tres cosas: qué se hizo, por qué, y qué pasaría con la opción más obvia.

## 1. El backend vive en `backend/`

**Qué:** la raíz del repositorio tiene `backend/`, `database/`, `docs/` y, más adelante, `frontend/`.

**Por qué:** un cambio que toca la API, la base de datos y su documentación queda en una sola rama y una sola revisión.

**La opción obvia:** un repositorio por pieza. Con una sola persona, obligaría a coordinar versiones sin ganar nada.

## 2. SQL escrito a mano en vez de repositorios generados

**Qué:** los adaptadores usan `DatabaseClient` con SQL visible. Se quitó el `ReactiveCrudRepository` que genera el scaffold.

**Por qué:** aquí el SQL **es** la regla de negocio. `AND balance >= :amount` evita el sobregiro y `ORDER BY … FOR NO KEY UPDATE` evita el deadlock. Quien revise debe poder leerlos.

**La opción obvia:** `repository.save(cuenta)`. Lee el saldo, lo cambia en Java y lo escribe completo. Dos solicitudes a la vez se pisan y se pierde dinero.

## 3. Comprobar cuántas filas cambiaron

**Qué:** `Rows.requireExactly` convierte en error un `UPDATE` que no tocó la fila esperada.

**Por qué:** para SQL, cambiar cero filas es un éxito. Si la cuenta destino no tiene saldo, el crédito "funciona" y el dinero desaparece.

**La opción obvia:** ignorar el número. El error aparece días después, en la conciliación.

## 4. La base de datos repite reglas que Java ya comprueba

**Qué:** el saldo no negativo, el asiento equilibrado y los estados válidos están en Java y también en PostgreSQL.

**Por qué:** Java da un mensaje claro. PostgreSQL es la última barrera cuando alguien escribe otro camino, corre un script o comete un error.

**La opción obvia:** validar solo en Java para no repetir. Basta un olvido para corromper el dinero.

## 5. La aplicación no es dueña de sus tablas

**Qué:** la API entra con un usuario que no puede modificar ni borrar el ledger, ni cambiar el esquema.

**Por qué:** "el ledger es inmutable" deja de ser una promesa y pasa a ser un permiso. Si alguien logra inyectar SQL, tampoco puede reescribir la historia.

**La opción obvia:** usar el mismo usuario para todo. Es más cómodo hasta el primer error.

## 6. Pruebas contra PostgreSQL de verdad

**Qué:** Testcontainers levanta un PostgreSQL 18 y aplica las migraciones reales.

**Por qué:** lo que se prueba son bloqueos, esperas y permisos. Una base de datos en memoria no los imita igual.

**La opción obvia:** H2. Es más rápida, y puede aprobar código que en PostgreSQL falla.

## 7. Romper cada paso a propósito

**Qué:** una prueba hace fallar la transferencia después de cada una de sus seis escrituras y comprueba que no queda rastro.

**Por qué:** "es transaccional" es fácil de decir y fácil de romper. Un `subscribe()` suelto saca un paso de la transacción sin dar ningún error.

**La opción obvia:** probar solo el camino feliz, que pasa igual aunque la transacción no exista.

## 8. La misma respuesta para "no existe" y "no es tuya"

**Qué:** una cuenta ajena produce el mismo código y el mismo mensaje que una inexistente.

**Por qué:** si fueran distintos, alguien podría probar identificadores y descubrir cuáles son reales.

**La opción obvia:** responder "no tienes permiso". Parece más honesto y le confirma al atacante que la cuenta existe.

## 9. Fechas truncadas a microsegundos

**Qué:** la hora de una transferencia se recorta a microsegundos antes de guardarla.

**Por qué:** Java maneja nanosegundos y PostgreSQL guarda microsegundos. Sin recortar, la primera respuesta y su repetición tendrían fechas distintas, y la repetición debe ser idéntica.

**La opción obvia:** `Instant.now()` directo. El error solo se ve al comparar ambas respuestas.

## 10. El tiempo de espera de los bloqueos es de la conexión

**Qué:** `lockTimeout` se configura una vez en el pool.

**Por qué:** protege también las consultas que alguien agregue después sin acordarse de ponerlo.

**La opción obvia:** escribir `SET LOCAL lock_timeout` en cada caso de uso. Tarde o temprano se olvida en uno.

## 11. PostgreSQL 18

**Qué:** se usa la versión 18 aunque ya existe la 19.

**Por qué:** la 18 lleva más tiempo recibiendo correcciones, y el proyecto no necesita nada exclusivo de la 19.

**La opción obvia:** la más nueva. En un banco, la base de datos suele ser lo último que se actualiza.

## 12. Git Flow, y cuándo no usarlo

**Qué:** `main` guarda versiones entregadas, `develop` integra, y cada historia vive en `feature/CB-xxx-nombre`. Se integra con `--no-ff` para conservar la rama en la historia.

**Por qué:** Dairo lo eligió, y encaja con un proyecto que se entrega por versiones.

**Lo que debe saber un senior:** en un equipo que despliega varias veces al día, Git Flow estorba. Ahí conviene trunk-based: ramas de horas y despliegue continuo.

## 13. El plugin no envía estadísticas

**Qué:** `analytics=false` en `gradle.properties`.

**Por qué:** el scaffold manda datos de uso a Google Analytics de forma predeterminada. En un proyecto bancario, una herramienta no debe enviar nada afuera sin que alguien lo decida.

## 14. BlockHound vigila las pruebas, con una sola excepción

**Qué:** el scaffold activa BlockHound, que hace fallar una prueba si algo bloquea un hilo de WebFlux. Se permitió un único caso: el generador de números aleatorios seguros.

**Qué pasó:** al correr las primeras pruebas, 11 de 17 fallaron. Crear un UUID usa `SecureRandom`, que en Linux lee el archivo `/dev/urandom`, y BlockHound marca toda lectura de archivos.

**Por qué la excepción es correcta:** esa lectura no espera a nadie; el sistema responde de inmediato. El permiso cubre solo esos dos métodos, así que cualquier otra lectura sigue fallando.

**La opción obvia:** apagar BlockHound. Se perdería el aviso el día que alguien llame de verdad a algo lento.

## 15. Pruebas de mutación solo en el dominio

**Qué:** Pitest cambia el código a propósito (por ejemplo, `>` por `>=`) y revisa si alguna prueba lo nota. Se usa en `model` y `usecase`, no en la API ni en el adaptador de PostgreSQL.

**Por qué:** la cobertura dice qué líneas se ejecutaron. La mutación dice si las pruebas se darían cuenta de un error. En el adaptador, cada cambio arrancaría su propio PostgreSQL y tardaría demasiado.

**La opción obvia:** perseguir 100 % de cobertura. Una prueba sin comprobaciones también suma cobertura.

## 16. El estado del cliente se revisa sin bloquearlo

**Qué:** la transferencia bloquea las cuentas, pero no al cliente.

**Por qué:** bloquear al cliente pondría en fila todas las operaciones de todas sus cuentas. El costo es pequeño: una transferencia que ya empezó puede terminar aunque bloqueen al cliente en ese instante. Para detener el dinero de inmediato se bloquea la cuenta.

**La opción obvia:** bloquearlo todo por seguridad. El sistema se vuelve lento sin evitar pérdidas.

## 17. Una migración publicada no se edita

**Qué:** el cambio en `idempotency_record` está en `V3`, aunque era más corto corregir `V1`.

**Por qué:** la versión 0.1.0 ya se publicó. Quien la instaló tiene `V1` aplicada, y Flyway se detiene si el archivo cambia. Agregar una migración lleva a todos al mismo punto.

**La opción obvia:** editar `V1`. Funciona en una base de datos nueva y falla en todas las que ya existen.

## 18. Abrir una cuenta también es idempotente

**Qué:** la apertura usa una clave, igual que la transferencia.

**Por qué:** una cuenta puede nacer con dinero. Si la respuesta se pierde y el operador repite, sin clave habría dos cuentas y el doble de fondos.

**La opción obvia:** proteger solo las transferencias, porque "ahí es donde se mueve el dinero".

## 19. Guardar y atender el error, en vez de consultar antes

**Qué:** el registro no pregunta si el cliente existe. Lo guarda, y una restricción única de PostgreSQL rechaza el duplicado.

**Por qué:** entre la consulta y el guardado cabe otra solicitud. Una prueba registra a la misma persona 10 veces a la vez: una se guarda y nueve reciben `CUSTOMER_ALREADY_EXISTS`.

**La opción obvia:** `if (existe) error; else guardar`. Pasa todas las pruebas que hacen una solicitud a la vez.

## 20. Números de cuenta al azar

**Qué:** cada cuenta recibe doce dígitos aleatorios. Si el número ya existe, se genera otro y se repite la transacción.

**Por qué:** es la misma razón del ADR-006: un consecutivo revela cuántas cuentas hay y permite adivinar la siguiente. No lleva dígito de verificación porque nadie lo escribe a mano todavía: las transferencias usan el identificador.

**La opción obvia:** `MAX(numero) + 1`. Además de predecible, dos aperturas simultáneas obtienen el mismo número.

## 21. Los datos personales no llegan a los logs

**Qué:** al imprimir un cliente, un documento o una cuenta, el texto oculta los datos. El error de cliente duplicado tampoco conserva el mensaje original de PostgreSQL, que incluye el número de documento.

**Por qué:** los logs los lee mucha más gente que la base de datos, y se copian a otros sistemas.

**La opción obvia:** confiar en que nadie escriba `log.info(cliente)`. Un `record` de Java imprime todos sus campos de forma automática.

## 22. El contrato de la API se escribe a mano y una prueba lo vigila

**Qué:** el contrato es `openapi.yaml`, un archivo que la API publica en `/openapi.yaml`. Una prueba lo descarga y lo compara con el código: rutas, campos y códigos de error.

**Por qué:** quien consume la API lee el contrato, no el código. Escribirlo obliga a pensar en esa persona, y un cambio se ve claro al revisarlo.

**La opción obvia:** generar el contrato con anotaciones. Siempre coincide con el código, y por eso también publica los errores: si alguien renombra un campo, el contrato cambia sin que nadie lo note.

**Su límite:** la prueba compara nombres, no los tipos ni los formatos de cada campo.

## 23. Los errores salen por un solo lugar

**Qué:** `ProblemHandler` convierte cualquier error en Problem Details (RFC 9457), venga de un controlador, de un filtro o de una ruta que no existe. Cada respuesta trae un `code` estable.

**Por qué:** un programa decide con `code`; el texto es para personas y puede cambiar. Un error que no esperábamos responde "Ocurrió un error inesperado" y su detalle queda solo en el log.

**Un detalle útil:** el `switch` que asigna el estado HTTP no tiene rama por defecto. Si alguien agrega un código de error y olvida su estado, el proyecto no compila.

**La opción obvia:** un `try/catch` en cada controlador, o devolver el mensaje de la excepción. Ese mensaje puede contener nombres de tablas o servidores.

## 24. El dinero viaja como texto

**Qué:** el JSON lleva `"amount": "150000.00"`, con comillas.

**Por qué:** JavaScript guarda los números en binario. `0.1 + 0.2` da `0.30000000000000004`, y un número de más de 15 cifras puede cambiar al leerlo. Como texto, llega igual que salió.

**La opción obvia:** `"amount": 150000.00`. Funciona con los importes de las pruebas y falla con los grandes.

## 25. La API estuvo cerrada antes de tener seguridad

**Qué:** en CB-006, la API ya exigía una identidad y solo un modo local aceptaba una de prueba. CB-007 borró ese modo y puso Keycloak en su lugar. Los controladores no cambiaron.

**Por qué:** si olvidábamos algo, el resultado era una API que no responde, no una API abierta. La API solo escucha en este computador, salvo que se configure otra cosa.

**La opción obvia:** dejarla abierta "por ahora". Ese ahora suele llegar a producción.

## 26. El orden de los filtros importa

**Qué:** primero las cabeceras de seguridad, luego CORS y al final la identidad.

**Qué pasó:** en la primera versión, la respuesta 401 salía sin cabeceras de seguridad. Una prueba lo mostró. El mismo orden habría impedido usar la API desde Angular: el navegador pregunta primero con `OPTIONS`, sin token, y habría recibido un 401.

**La opción obvia:** no declarar el orden y confiar en el que use Spring.

## 27. Comprobar para quién es el token

**Qué:** la API revisa la firma, el vencimiento, quién emitió el token y su audiencia, es decir, para qué API se emitió. También fija el algoritmo de firma en RS256.

**Por qué:** Keycloak firma los tokens de todas las aplicaciones con la misma llave. Sin revisar la audiencia, un token emitido para otra aplicación, quizá menos cuidada, abriría el banco.

**Cómo se comprobó:** una prueba parte de un token válido y le cambia una sola cosa cada vez: vencido, de otro emisor, para otra API, firmado por otro, sin firma. Todos reciben 401.

**La opción obvia:** revisar que la firma sea válida. Es lo primero que muestran los tutoriales, y el token de la otra aplicación también tiene una firma válida.

## 28. El rol abre la puerta, el caso de uso revisa la cuenta

**Qué:** el rol dice qué puede hacer alguien: `operator` abre cuentas y `customer` transfiere. De quién es cada cuenta lo comprueba el caso de uso con la base de datos.

**Por qué:** todos los clientes tienen el mismo rol. Si solo revisáramos el rol, cualquier cliente podría mover el dinero de otro. Es el primer riesgo de la lista de OWASP para API, donde se llama BOLA.

**Una ruta sin regla queda bloqueada.** Si alguien crea una y olvida decir quién la usa, responde 403.

## 29. No poder comprobar un token no es un token malo

**Qué:** si Keycloak no responde y faltan sus llaves públicas, la API responde 503 y no deja entrar a nadie.

**Qué pasó:** la primera versión respondía 500, porque Spring trata ese caso como un error inesperado. Una prueba con las llaves desconectadas lo mostró.

**Por qué no 401:** un 401 le dice a la aplicación que la sesión terminó. Una falla de un minuto cerraría la sesión de todos los clientes.

## 30. Un cliente de Keycloak para la web y otro para la terminal

**Qué:** la web usará el flujo con código y PKCE, donde la contraseña solo se escribe en la página de Keycloak. Para probar con `curl` hay otro cliente, que cambia usuario y contraseña por un token.

**Por qué:** ese segundo flujo es cómodo, pero la aplicación ve la contraseña, y OAuth 2.1 lo elimina. Aquí existe solo en el realm de ejemplo.

**Los tokens no llevan nombre ni correo.** La API no los necesita, y un token termina copiado en muchos sitios.

## 31. Paginar con un cursor

**Qué:** cada página de movimientos dice cuál fue su último movimiento, y la siguiente empieza justo después.

**Por qué, primero lo correcto:** con `OFFSET 20`, "la segunda página" significa "salta 20". Si llega un movimiento mientras lees, todo se corre un puesto y el último de la página 1 aparece otra vez en la 2. Una prueba lee de a 3 mientras llegan 60 movimientos nuevos: los 40 que ya estaban salen una sola vez.

**Y también es más rápido.** Medido en PostgreSQL 18 con un millón de líneas repartidas en mil cuentas, para leer 20 movimientos antiguos:

| Forma | Bloques leídos | Tiempo |
|---|---|---|
| `OFFSET 900` | 1.011 | 1,30 ms |
| Cursor, sin el índice nuevo | 265 | 1,29 ms |
| Cursor, con el índice nuevo | 23 | 0,05 ms |

`OFFSET` lee y descarta todo lo anterior, así que empeora con cada página. El cursor cuesta lo mismo en la primera que en la última.

**La opción obvia:** `LIMIT 20 OFFSET 20`. Con 50 filas de prueba no se nota ninguno de los dos problemas.

**Lo que se pierde:** no se puede saltar a "la página 7", solo a la siguiente.

## 32. Ordenar por el número de línea, no por la fecha

**Qué:** el extracto se ordena por el número que PostgreSQL asigna a cada línea del ledger.

**Por qué:** dos movimientos pueden tener la misma fecha, y entonces el orden es ambiguo y el cursor puede saltarse uno. El número es único.

**La trampa:** en general, un número menor puede confirmarse después que uno mayor, y un lector lo perdería. Aquí no pasa dentro de una cuenta, porque quien escribe la tiene bloqueada (ADR-002) y pide el número con el bloqueo puesto. Si algún día se escribe en el ledger sin ese bloqueo, esta paginación deja de ser segura.

**El número no sale de la base de datos** (ADR-006): el cursor que ve el cliente es el identificador del asiento, un UUID.

## 33. Una sola comprobación de propiedad

**Qué:** `AccountOwnership` comprueba que la cuenta es de quien llama, y la usan la transferencia, el saldo y los movimientos.

**Por qué:** es la regla de seguridad más importante de la API. Copiada en cada caso de uso, un día alguien corrige dos copias y olvida la tercera.

**La opción obvia:** copiarla, porque son pocas líneas. Con la primera copia todavía no se nota; con la tercera, ya hay que buscarlas.

## 34. Un identificador que sigue la solicitud

**Qué:** cada solicitud tiene un identificador de traza. Aparece en los logs y en las respuestas de error, como `traceId`.

**Por qué:** cuando alguien dice "me falló una transferencia", ese dato lleva directo a su solicitud. Sin él hay que adivinar por la hora.

**Lo difícil con WebFlux:** en una aplicación tradicional, un hilo atiende la solicitud completa y el identificador se guarda en ese hilo. Aquí la solicitud entra por un hilo y termina en otro, el que recibe la respuesta de PostgreSQL. `context-propagation: auto` lo lleva de uno a otro. Una prueba lo comprueba, y falla si se quita esa opción.

**Su límite:** los logs internos del driver de PostgreSQL no llevan el identificador, porque se escriben fuera de Reactor.

**La opción obvia:** guardar un UUID en el `MDC` al recibir la solicitud. Funciona hasta el primer cambio de hilo; después falta o, peor, aparece el de otra persona.

## 35. Una línea por solicitud, sin copiar lo que llega

**Qué:** el log anota el método, la ruta declarada, el estado y la duración: `GET /api/v1/accounts/{accountId}/balance 200 OK 26 ms`.

**Por qué la ruta declarada:** la recibida la escribe quien llama, y puede traer datos personales o texto pensado para engañar a quien lee el log.

**La opción obvia:** anotar la solicitud completa "para depurar". Así llegan los documentos y los tokens a los logs.

## 36. Contar errores por código, nunca por cliente

**Qué:** hay una métrica con los errores por código y otra con las transacciones repetidas por un deadlock. Spring agrega la duración de las solicitudes y el uso del pool de conexiones.

**Por qué:** cada valor distinto de una etiqueta crea una serie nueva en la base de métricas. Los códigos son unas veinte series; los clientes pueden ser miles, y agotan su memoria.

**Para una pregunta sobre un cliente** se usan los logs y las trazas.

## 37. La API envía sus métricas, nadie entra a buscarlas

**Qué:** se usa OpenTelemetry, que envía trazas y métricas. Se quitó la dirección `/actuator/prometheus` que propone el scaffold.

**Por qué:** esa dirección tendría que quedar abierta o necesitar otra credencial, y muestra rutas, errores y volumen de uso. OpenTelemetry además es un estándar: cambiar Grafana por otra herramienta no toca el código.

**La opción obvia:** dejar `/actuator/prometheus` pública "porque son solo métricas".

## 38. Probar al vigilante

**Qué:** una prueba bloquea a propósito un hilo de los que atienden solicitudes y exige que BlockHound lo detecte.

**Por qué:** BlockHound avisa haciendo fallar otras pruebas. Si una actualización lo desactivara, todas pasarían igual y nadie lo sabría. El silencio de una alarma puede significar que todo va bien o que está desconectada.

## 39. El reloj también puede retroceder

**Qué:** la fecha de registro de un asiento nunca es anterior a la del último asiento de las mismas cuentas. Si el reloj marca menos, se usa esa última fecha.

**Por qué:** los servidores corrigen su reloj contra una referencia, y a veces la corrección es hacia atrás. Dos movimientos podían quedar con las fechas al revés de como ocurrieron, y una consulta del saldo en una fecha pasada daría un resultado que nunca existió.

**Cómo se descubrió:** una prueba falló solo algunas veces. Repetirla hasta que pasara habría escondido el problema. Las fechas guardadas mostraron que el reloj de Docker en Windows había retrocedido casi un segundo.

**Lo que se aprende:** el orden lo da el bloqueo de la cuenta, no el reloj. Por eso el extracto se pagina por número de línea y no por fecha.

## 40. Una confirmación de RabbitMQ no significa que alguien recibió el evento

**Qué:** la API publica con `mandatory`. Si ninguna cola recibe el evento, RabbitMQ lo devuelve y sigue pendiente en Outbox.

**Por qué:** RabbitMQ confirma también los mensajes que ninguna cola recibe, y después los descarta. Marcar el evento como publicado sería perderlo.

**La opción obvia:** activar las confirmaciones y dar el tema por resuelto. Funciona hasta el día en que alguien borra una cola.

## 41. Una librería puede cambiar piezas que no son suyas

**Qué:** la configuración de Reactive Commons se carga al final, después de la de Spring Boot.

**Por qué:** la librería crea un convertidor de JSON y un registro de métricas si todavía no existen. Cargada primero, los suyos reemplazaban a los de toda la aplicación: los errores de la API perdieron el `code` y el `traceId`, y las métricas habrían dejado de llegar a Grafana.

**Cómo se descubrió:** fallaron pruebas de la API que no tienen relación con RabbitMQ. Por eso se corren todas y no solo las del cambio.

## 42. RabbitMQ caído no significa API caída

**Qué:** `/actuator/health` no incluye a RabbitMQ.

**Por qué:** un orquestador reinicia o deja de enviar solicitudes a una aplicación que no está sana. La API puede mover dinero sin RabbitMQ, porque los eventos esperan en Outbox. Incluirlo convertiría una demora en los avisos en una caída del banco.

**Cómo se vigila:** con la métrica de publicaciones fallidas, que sirve para una alerta.

## 43. Publicar el lote a la vez, no uno por uno

**Qué:** los 100 eventos de un lote se envían a la vez y se marcan solo los confirmados.

**Por qué:** si RabbitMQ no responde, el lote espera un tiempo límite de 3 segundos y no 100 seguidos. Además, un evento defectuoso no detiene a los demás.

**El costo:** pueden llegar en otro orden. Ya estaba aceptado, porque con dos copias de la API tampoco hay orden.

## 44. Reconocer un evento repetido con la base de datos, no con la memoria

**Qué:** el consumidor guarda el identificador del evento y su efecto en la misma transacción. Si el identificador ya existe, no hace nada.

**Por qué:** si se guardaran por separado, una caída entre los dos pasos perdería el efecto o lo repetiría. Y consultar primero para insertar después falla cuando las dos copias llegan a la vez: ambas ven que no existe.

**La opción obvia:** una lista de identificadores en memoria. Se pierde al reiniciar y cada copia de la aplicación tendría la suya.

## 45. Una cola llamada DLQ que no guarda los mensajes fallidos

**Qué:** la aplicación crea su propia cola, `corebank360.deadLetters`, y no procesa ningún evento hasta que exista.

**Por qué:** Reactive Commons crea una cola terminada en `.DLQ`, pero solo la usa como sala de espera entre intentos. Cuando se agotan, publica el mensaje con el sufijo `.dlq`; si nadie lo recibe, lo descarta sin que falle nada.

**Lo que se aprende:** un nombre no es una garantía. La prueba hace fallar un mensaje de verdad y comprueba que quedó guardado.

## 46. Reprocesar desde Outbox

**Qué:** para reprocesar, un operador marca el evento como pendiente y el publicador lo envía con el mismo identificador.

**Por qué:** Outbox conserva el evento original y quienes ya lo procesaron lo reconocen. La copia de la cola queda como evidencia hasta que alguien la borra.

**La opción obvia:** mover mensajes a mano entre colas. Depende de la consola, no deja registro y permite reenviar un contenido alterado.

## 47. Una excepción pequeña para BlockHound

**Qué:** se permiten las esperas dentro del método con el que el cliente de RabbitMQ lee sus respuestas.

**Por qué:** usa candados de microsegundos en su propio hilo, que no atiende solicitudes. La excepción nombra ese método y nada más: permitir todo el paquete escondería un problema real.

## 48. Reversar sin clave de idempotencia

**Qué:** repetir la solicitud de reverso devuelve el reverso que ya existe, sin pedir una `Idempotency-Key`.

**Por qué:** una transferencia puede repetirse a propósito, y por eso necesita una clave que distinga la repetición del reintento. Un reverso solo puede ocurrir una vez por transferencia, así que la transferencia misma es la clave.

**El detalle que importa:** el reverso anterior se busca después de bloquear las cuentas. Si se buscara antes, dos solicitudes a la vez verían que no existe. Un índice único en la base de datos es la segunda barrera.

## 49. Dos fechas para responder dos preguntas

**Qué:** el saldo histórico acepta `effectiveAt` (cuándo ocurrió) y `knownAt` (qué sabía el banco).

**Por qué:** si hoy se corrige un error de ayer, el saldo real de ayer cambia, pero el extracto que el cliente recibió ayer no era falso: era lo que se sabía. Un auditor necesita las dos respuestas.

**La opción obvia:** guardar solo la fecha de creación, o editar el movimiento equivocado. Después nadie puede explicar por qué el banco tomó una decisión.

## 50. Esperar a las operaciones en curso antes de mirar el pasado

**Qué:** la consulta histórica bloquea la cuenta un instante, la suelta y entonces suma.

**Por qué:** una transferencia toma su fecha antes del `COMMIT`. En ese intervalo ya tiene fecha pero nadie la ve, y la misma pregunta daría dos respuestas distintas. Esperar a que termine lo evita. La suma se hace sin bloqueo para no detener las transferencias.

**El detalle que importa:** la aplicación y PostgreSQL tienen relojes distintos, y a veces difieren en décimas de segundo. Los asientos llevan la hora de PostgreSQL. Por eso, para saber si una fecha es futura se le pregunta la hora a PostgreSQL. Con el reloj de la aplicación se rechazaba, como si fuera del futuro, la fecha que el propio extracto acababa de mostrar. Lo descubrió una prueba al correr en otro computador.

## 51. La conciliación avisa, no corrige

**Qué:** si un saldo no coincide con sus asientos, se guarda la diferencia y se avisa. El saldo no se toca.

**Por qué:** la diferencia es el síntoma de un defecto. Si el proceso la corrigiera, el defecto seguiría ahí y nadie se enteraría: se habría borrado la pista.

**La opción obvia:** un `UPDATE` nocturno que iguale el saldo al ledger. Deja todo en verde y esconde el problema.

## 52. Comparar en una sola consulta

**Qué:** el saldo y la suma de los asientos se leen en la misma instrucción SQL.

**Por qué:** en Read Committed, cada instrucción ve una fotografía de la base de datos. Con dos consultas, una transferencia que confirme entre ambas aparecería en una y no en la otra, y se reportaría un error que no existe.

**El costo:** suma el ledger completo. Con pocos datos es rápido; con muchos, un banco parte del último saldo conciliado y suma solo lo nuevo.

## 53. Una diferencia que sigue mañana es la misma

**Qué:** cada cuenta tiene como máximo una diferencia abierta. La siguiente conciliación la actualiza en vez de crear otra.

**Por qué:** con una fila nueva cada día, una sola falla llenaría el reporte y ocultaría las demás. Lo garantiza un índice único parcial, así que tampoco importa si dos copias de la API concilian a la vez.

## 54. Hacer fila fuera de la base de datos

**Qué:** cada cuenta puede tener hasta 4 transferencias en curso. Las demás esperan antes de pedir una conexión.

**Por qué:** una cuenta muy activa ocupaba todas las conexiones y frenaba a clientes que no tenían nada que ver. La historia completa está en el [incidente 001](incidentes/001-cuenta-muy-activa.md).

**La opción obvia:** un pool más grande. Se probó con el doble y la misma cuenta lo llenó.

**El detalle que importa:** se pasa por orden de llegada, con una fila por cada cuenta llena. Si cada transferencia reintentara por su cuenta, alguna podría perder siempre.

## 55. Preguntar de forma que el índice sirva

**Qué:** el extracto busca la cuenta contable con una subconsulta y no con un `JOIN`.

**Por qué:** con el `JOIN`, PostgreSQL no sabía que era una sola cuenta y ordenaba toda la historia para dar 20 filas. Pasó de 145 a 0,15 ms sin agregar ningún índice. Las [mediciones](consultas.md) explican cómo leer el plan.

## 56. El token en memoria y no en localStorage

**Qué:** la página web guarda la sesión en memoria. Al recargar, vuelve a Keycloak, que recuerda a la persona y la devuelve sin pedir la contraseña.

**Por qué:** cualquier script que logre entrar en la página puede leer `localStorage` y llevarse el token. En memoria es bastante más difícil.

**La opción obvia:** guardarlo en `localStorage` para no perderlo al recargar. Funciona, y por eso se ve en tantos tutoriales.

## 57. El botón desactivado no evita la doble transferencia

**Qué:** la clave de idempotencia nace cuando la persona revisa la transferencia, y es la misma en todos los reintentos. El botón además ignora un segundo clic.

**Por qué:** desactivar el botón solo sirve contra el doble clic. No sirve si la respuesta se pierde: la persona no sabe si el dinero salió y vuelve a intentar. Con la misma clave, repetir es seguro.

**El detalle que importa:** si no se sabe qué pasó, la página ofrece "Comprobar de nuevo" y no deja cambiar el importe. Tras un rechazo claro sí se puede corregir, y ahí nace otra clave.

**Lo que falta:** si la persona recarga la página en ese momento, la clave se pierde. Debe mirar sus movimientos antes de repetir.

## 58. Confirmar el destinatario con el nombre incompleto

**Qué:** antes de enviar se muestra `L*** P***` para el número de cuenta escrito.

**Por qué:** un dígito mal escrito manda el dinero a otra persona, y recuperarlo es difícil. Ver las iniciales basta para notar el error.

**El riesgo:** alguien podría probar números para averiguar quién tiene cuenta. Por eso el nombre va incompleto, el número se elige al azar entre 900.000 millones y hay que estar identificado. En producción se limitarían además las consultas por persona.

## 59. No adivinar un importe ambiguo

**Qué:** `50.000,50` se acepta; `50.50` se rechaza con un ejemplo.

**Por qué:** en Colombia el punto separa miles. `50.50` podría ser cincuenta pesos con cincuenta o un error de quien quiso escribir otra cosa. Con dinero, preguntar es mejor que adivinar. El importe viaja como texto porque un número de JavaScript pierde centavos cuando es muy grande.
