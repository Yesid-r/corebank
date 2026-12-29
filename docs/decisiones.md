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

**Qué:** Pitest cambia el código a propósito (por ejemplo, `>` por `>=`) y revisa si alguna prueba lo nota. Se usa en `model` y `usecase`, no en el adaptador de PostgreSQL.

**Por qué:** la cobertura dice qué líneas se ejecutaron. La mutación dice si las pruebas se darían cuenta de un error. En el adaptador, cada cambio arrancaría su propio PostgreSQL y tardaría demasiado.

**La opción obvia:** perseguir 100 % de cobertura. Una prueba sin comprobaciones también suma cobertura.

## 16. El estado del cliente se revisa sin bloquearlo

**Qué:** la transferencia bloquea las cuentas, pero no al cliente.

**Por qué:** bloquear al cliente pondría en fila todas las operaciones de todas sus cuentas. El costo es pequeño: una transferencia que ya empezó puede terminar aunque bloqueen al cliente en ese instante. Para detener el dinero de inmediato se bloquea la cuenta.

**La opción obvia:** bloquearlo todo por seguridad. El sistema se vuelve lento sin evitar pérdidas.
