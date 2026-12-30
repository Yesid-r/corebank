# Modelo de dominio

CoreBank 360 · v2, ajustes aceptados · 28 de diciembre de 2026

## Relaciones

```mermaid
erDiagram
    CUSTOMER ||--o{ ACCOUNT : posee
    ACCOUNT ||--|| ACCOUNT_BALANCE : "saldo operativo"
    ACCOUNT ||--|| LEDGER_ACCOUNT : "se contabiliza en"
    ACCOUNT ||--o{ TRANSFER : "origen o destino"
    TRANSFER |o--o| JOURNAL_ENTRY : genera
    JOURNAL_ENTRY ||--|{ LEDGER_ENTRY : contiene
    LEDGER_ACCOUNT ||--o{ LEDGER_ENTRY : recibe
    JOURNAL_ENTRY |o--o| JOURNAL_ENTRY : reversa
```

## Entidades

| Entidad | Atributos | Notas |
|---|---|---|
| **Customer** | customerId, identitySubject, documentType, documentNumber, fullName, email, status | `ACTIVE`, `BLOCKED`, `INACTIVE` |
| **Account** | accountId, customerId, accountNumber, type, currency, status, createdAt | `SAVINGS`/`CHECKING`; `ACTIVE`, `BLOCKED`, `CLOSED` |
| **AccountBalance** | accountId, balance, version, updatedAt | Proyección. Solo cambia junto con un asiento |
| **LedgerAccount** | ledgerAccountId, kind, normalSide, accountId, currency | `CUSTOMER_DEPOSIT` o `FUNDING`; accountId vacío en las internas |
| **Transfer** | transferId, sourceAccountId, destinationAccountId, amount, status, rejectionReason, createdAt | `COMPLETED` o `REJECTED` |
| **JournalEntry** | journalEntryId, type, transferId, reversesEntryId, effectiveAt, recordedAt | `OPENING`, `TRANSFER`, `REVERSAL`, `ADJUSTMENT` |
| **LedgerEntry** | ledgerEntryId, journalEntryId, ledgerAccountId, side, amount | Inmutable; importe siempre positivo |

## Cambios frente al documento maestro

| Cambio | Motivo |
|---|---|
| Se agrega `LedgerAccount` | El asiento de apertura necesita una contraparte que no es una cuenta de cliente |
| `JournalEntry` recibe `type`, y `transferId` pasa a ser opcional | Aperturas, reversos y ajustes no nacen de una transferencia |
| `JournalEntry` pierde `status` | Si existe, está contabilizado. Un estado editable contradice la inmutabilidad |
| Las fechas viven solo en `JournalEntry` | Todas las líneas de un asiento comparten fecha; duplicarla permite que se contradigan |
| `Transfer` pierde `PENDING` | Todo ocurre en una transacción, así que nadie llegaría a verlo. Volverá si hay transferencias asíncronas |
| `Customer` recibe `identitySubject` | Une el usuario de Keycloak con el cliente; sin él no se puede cumplir RN-03 |

## Agregados

| Agregado | Protege | No le corresponde |
|---|---|---|
| Customer | Identidad y estado | Conocer sus cuentas |
| Account | Ciclo de vida; solo se cierra con saldo cero | Cambiar el saldo |
| Transfer | Estado final y motivo del rechazo | Escribir en el ledger |
| JournalEntry | Equilibrio, mínimo dos líneas, inmutabilidad | Conocer saldos |

`ExecuteTransfer` coordina los agregados. Se confirman juntos en una transacción porque el dinero exige consistencia inmediata. Es una excepción deliberada a la guía de modificar un agregado por transacción.

## Puertos

Viven en `domain/model`, en el paquete `gateways` de cada concepto. Los implementa la infraestructura.

| Puerto | Para qué | Lo implementa |
|---|---|---|
| `UnitOfWork` | Abrir la transacción | `r2dbc-postgresql` |
| `CustomerRepository` | Registrar clientes y buscarlos | `r2dbc-postgresql` |
| `AccountRepository` | Abrir, consultar el saldo, bloquear, debitar y acreditar | `r2dbc-postgresql` |
| `TransferRepository` | Guardar y consultar transferencias | `r2dbc-postgresql` |
| `ReversalRepository` | Guardar intentos de reverso y buscar el completado | `r2dbc-postgresql` |
| `LedgerRepository` | Agregar asientos, listar movimientos y calcular saldos históricos | `r2dbc-postgresql` |
| `IdempotencyRepository` | Reservar la clave y leer el resultado original | `r2dbc-postgresql` |
| `OutboxRepository` | Guardar, tomar y marcar eventos | `r2dbc-postgresql` |
| `ReconciliationRepository` | Comparar saldos y ledger en una consulta, y guardar las diferencias | `r2dbc-postgresql` |
| `ProcessedEventRepository` | Recordar qué eventos ya produjeron efecto | `r2dbc-postgresql` |
| `AuditRepository` | Agregar constancias | `r2dbc-postgresql` |
| `EventsGateway` | Publicar un evento | `async-event-bus` |

## Objetos de valor

`Money`, `AccountNumber`, `DocumentNumber`, `IdempotencyKey`, `Fingerprint` y los identificadores `CustomerId`, `AccountId` y `TransferId`. Tener un tipo por identificador impide pasar una cuenta donde va un cliente. `TransferReference` queda para cuando la API la necesite.

```java
public record Money(BigDecimal amount, Currency currency) {
    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        amount = normalize(amount);   // rechaza 10.005 y deja iguales 10.0 y 10.00
    }
}
```

`BigDecimal.equals` compara también la escala: `10.0` y `10.00` son distintos. Por eso la escala se fija al construir el objeto. `Money` admite cero; la exigencia de ser mayor que cero pertenece a la transferencia.
