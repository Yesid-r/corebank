# Reglas de negocio

CoreBank 360 · v3, aprobada · 28 de diciembre de 2026

Cada regla dice quién la hace cumplir. "Base de datos" significa que la regla se sostiene aunque el código Java tenga un error.

## Reglas

| Regla | Enunciado | Dónde se cumple | Prueba que la cierra |
|---|---|---|---|
| RN-01 | Los importes son exactos, en COP, con máximo 2 decimales. Un importe con más decimales se rechaza; nunca se redondea. El monto transferido es mayor que cero. | `Money` y `NUMERIC(19,2)` | `10.005` se rechaza; `10.0` y `10.00` son iguales |
| RN-02 | Origen y destino son distintos, existen y están en estado `ACTIVE`. El estado se lee con la fila bloqueada. | `ExecuteTransfer` | Bloquear una cuenta mientras una transferencia espera hace que se rechace |
| RN-03 | Solo el titular `ACTIVE` puede debitar su cuenta. Conocer un identificador no concede permisos. | `ExecuteTransfer` | Un cliente que intenta debitar o consultar una cuenta ajena recibe 404 |
| RN-04 | Ninguna cuenta de cliente queda con saldo negativo. | Débito condicionado y `CHECK (balance >= 0)` | N débitos simultáneos sobre un saldo que alcanza para uno: solo uno se completa |
| RN-05 | Todo asiento tiene al menos dos líneas y débitos iguales a créditos por moneda. | `JournalEntry` y trigger diferido | Un asiento de 50.00 contra 49.99 falla en el `COMMIT` |
| RN-06 | El ledger es inmutable. Un error se corrige con un asiento inverso, y un asiento se reversa una sola vez. | Permisos sin `UPDATE`/`DELETE` y `UNIQUE (reverses_entry_id)` | `UPDATE` y `DELETE` fallan con el usuario de la aplicación |
| RN-07 | La misma clave de idempotencia con la misma solicitud devuelve el resultado original. Con una solicitud distinta se rechaza. | Clave primaria `(customer_id, idem_key)` | 20 solicitudes simultáneas con la misma clave producen un solo asiento |
| RN-08 | Saldos, asiento, transferencia, registro de idempotencia y evento Outbox se confirman en una sola transacción. | `UnitOfWork` | Un fallo inyectado en cada paso no deja rastro |
| RN-09 | Cada asiento tiene `effective_at` (cuándo aplica) y `recorded_at` (cuándo lo supo el sistema). | `JournalEntry` | Un ajuste retroactivo cambia el saldo efectivo, pero no lo que se sabía antes |
| RN-10 | La conciliación informa diferencias. Nunca corrige por sí sola. | `ReconcileUseCase` | Una diferencia sembrada aparece en el reporte y el saldo no cambia |
| RN-11 | Todo saldo nace de un asiento. No existe saldo inicial fuera del ledger. | `OpenAccount` | Reconstruir el saldo desde cero coincide con el operativo |

## Preguntas que estaban abiertas

### Qué significan DEBIT y CREDIT

El ledger se escribe **desde el punto de vista del banco**. El dinero de un cliente es una deuda del banco con él, es decir, un pasivo.

| Cuenta contable | Naturaleza | DEBIT | CREDIT |
|---|---|---|---|
| Depósito de cliente | Pasivo | Disminuye el saldo | Aumenta el saldo |
| Fondeo (interna) | Activo | Aumenta | Disminuye |

Saldo de un cliente = suma de `CREDIT` − suma de `DEBIT`. El importe de una línea siempre es positivo; el lado indica la dirección.

Ejemplo: Ana transfiere 50.000 COP a Luis.

| Cuenta | DEBIT | CREDIT |
|---|---:|---:|
| Depósito de Ana | 50.000 | |
| Depósito de Luis | | 50.000 |

### Saldo inicial

Una cuenta nace en cero. Si se abre con fondos ficticios, se registra un asiento `OPENING`: `DEBIT` a Fondeo y `CREDIT` al depósito del cliente. Fondeo no tiene saldo operativo, para que no se convierta en una fila que todas las aperturas se disputen. Su saldo se calcula desde el ledger.

### Fechas, retroactivos y reversos

- En una transferencia, `effective_at` y `recorded_at` son iguales.
- `recorded_at` se toma con `clock_timestamp()` **después** de obtener los bloqueos. Con `now()` se registraría el inicio de la transacción, y una que esperó mucho parecería anterior a la que la hizo esperar. Si el reloj retrocedió, se usa la fecha del último asiento de esas cuentas.
- Solo los reversos y ajustes internos pueden tener `effective_at` en el pasado. Nunca en el futuro.
- Un retroactivo puede dejar negativo un saldo **histórico**. Se acepta; RN-04 protege el saldo operativo.
- Un reverso que dejaría sin fondos al destinatario se rechaza y pasa a revisión manual.
- Los cierres contables quedan fuera de esta versión.

| Consulta | Filtro |
|---|---|
| Saldo efectivo en la fecha T | `effective_at <= T` |
| Saldo en T según lo que se sabía en K | `effective_at <= T AND recorded_at <= K` |

K debe ser anterior a cualquier transacción que siga abierta. De lo contrario, una transacción que confirme después cambiaría la respuesta. Por eso la consulta espera primero a que terminen las operaciones en curso de esa cuenta, y no acepta fechas futuras.

### Idempotencia

- La cabecera `Idempotency-Key` es obligatoria en `POST /transfers`, y su alcance es el cliente autenticado.
- Abrir una cuenta sigue la misma regla, porque puede registrar dinero.
- En una transferencia, la huella es SHA-256 de origen, destino, importe normalizado a 2 decimales y moneda.
- No hay estado `IN_PROGRESS`. El motivo está en el [ADR-004](adr/ADR-004-idempotencia.md).
- La retención publicada es de 30 días. En el laboratorio no se purga.

### Conciliación

- Compara, en una sola consulta, el saldo operativo con el calculado desde el ledger. Con dos consultas separadas, una transferencia intermedia crearía una diferencia falsa.
- También comprueba que el total de débitos del ledger sea igual al de créditos.
- Se ejecuta a diario, a las 2 a. m. de Bogotá, y cuando el rol `operator` la pide.
- Cada diferencia queda en estado `OPEN` hasta que una persona escriba su explicación, aunque el saldo vuelva a coincidir. Si después de revisarla sigue ahí, se abre otra.
- Revisar solo registra la explicación. Una explicación vacía o de más de 500 caracteres responde 400 `INVALID_REVIEW`; una diferencia que no está abierta, 404 `DIFFERENCE_NOT_FOUND`.

## Resultados de una transferencia

| Situación | HTTP | ¿Se guarda como `REJECTED`? |
|---|---|---|
| Completada, o repetición de una completada | 201 | No aplica |
| Falta la clave, importe inválido u origen igual a destino | 400 | No |
| Cuenta origen inexistente o ajena | 404 | No |
| Cliente que no está `ACTIVE` | 403 `CUSTOMER_NOT_OPERATIONAL` | No |
| Destino inexistente | 422 `DESTINATION_NOT_FOUND` | No |
| Fondos insuficientes | 422 `INSUFFICIENT_FUNDS` | Sí |
| Cuenta que no está `ACTIVE` | 422 `ACCOUNT_NOT_OPERATIONAL` | Sí |
| Misma clave con otra solicitud | 422 `IDEMPOTENCY_KEY_REUSED` | No |
| La solicitud original sigue en curso | 409 | No |
| Cuenta con demasiadas transferencias a la vez, se agotó la espera | 503 con `Retry-After` | No |

## Resultados al registrar clientes y abrir cuentas

| Situación | HTTP |
|---|---|
| Cliente o cuenta creados, o repetición de una apertura | 201 |
| Datos del cliente o de la cuenta inválidos | 400 `INVALID_CUSTOMER`, `INVALID_ACCOUNT` |
| Cliente inexistente | 404 `CUSTOMER_NOT_FOUND` |
| Cliente que no está `ACTIVE` | 403 `CUSTOMER_NOT_OPERATIONAL` |
| Documento o identidad ya registrados | 409 `CUSTOMER_ALREADY_EXISTS` |
| Misma clave con otra solicitud | 422 `IDEMPOTENCY_KEY_REUSED` |

Sin un token válido, la API responde 401 `UNAUTHENTICATED`; con un rol que no corresponde, 403 `FORBIDDEN`. Registrar clientes y abrir cuentas es del rol `operator`; transferir y consultar una cuenta, del rol `customer`. Consultar una cuenta ajena responde 404 `ACCOUNT_NOT_FOUND`, igual que una inexistente; un cursor o un tamaño de página inválido, 400 `INVALID_QUERY`. Si no se pueden obtener las llaves de Keycloak, nadie entra: 503 `IDENTITY_UNAVAILABLE`. Una solicitud que no se entiende recibe 400 `INVALID_REQUEST`.

Buscar un destinatario por su número es del rol `customer`: responde su cuenta y el nombre incompleto, 404 `ACCOUNT_NOT_FOUND` si no existe, o 400 `INVALID_QUERY` si el número está mal escrito.

Volver a enviar un evento es del rol `operator`: responde 202, o 404 `EVENT_NOT_FOUND` si no existe.

## Resultados de un reverso

Lo pide el rol `operator`, con un motivo y, si hace falta, una fecha desde la que aplica.

| Situación | HTTP |
|---|---|
| Reversada, o ya estaba reversada | 201 |
| Falta el motivo, o la fecha es anterior a la transferencia o futura | 400 `INVALID_REVERSAL` |
| Transferencia inexistente | 404 `TRANSFER_NOT_FOUND` |
| La transferencia fue rechazada y no movió dinero | 422 `TRANSFER_NOT_REVERSIBLE` |
| El destinatario ya no tiene fondos, o una cuenta está cerrada | 422 `REVERSAL_NEEDS_REVIEW`; el intento queda guardado |

## Repetir después de un rechazo

Un rechazo guardado también es idempotente. Si el cliente recibe fondos y quiere volver a intentarlo, usa una clave nueva.
