# Junior y senior, lado a lado

Un archivo por episodio de la [serie de videos](../docs/serie-videos.md). Cada uno tiene la versión junior, la prueba que muestra cómo falla y la versión senior ante el mismo problema. No usa nada de la aplicación: el código está reducido para que quepa en pantalla.

Necesita Java 25 y Docker en ejecución.

```bash
cd ejemplos
./gradlew test                                 # todos
./gradlew test --tests '*Episodio02*'          # uno
```

| Episodio | Qué le pasa al junior | Dónde está el código real |
|---|---|---|
| [1 Saldo](src/test/java/ejemplos/Episodio01SaldoTest.java) | Aparecen 50 y nadie sabe de dónde | [`V1__esquema_inicial.sql`](../database/migrations/V1__esquema_inicial.sql), `check_journal_entry_balanced` |
| [2 Doble gasto](src/test/java/ejemplos/Episodio02DobleGastoTest.java) | Entrega 160 con saldo de 100 | [`R2dbcAccountRepository`](../backend/infrastructure/driven-adapters/r2dbc-postgresql/src/main/java/co/com/corebank360/r2dbc/R2dbcAccountRepository.java), `debitIfSufficient` |
| [3 Deadlock](src/test/java/ejemplos/Episodio03DeadlockTest.java) | PostgreSQL cancela una de dos transferencias | El mismo archivo, `lock` |
| [4 Idempotencia](src/test/java/ejemplos/Episodio04IdempotenciaTest.java) | Una compra de 30 cuesta 60 | [`ExecuteTransferUseCase`](../backend/domain/usecase/src/main/java/co/com/corebank360/usecase/transfer/ExecuteTransferUseCase.java), `executeOnce` |
| [5 Dinero](src/test/java/ejemplos/Episodio05DineroTest.java) | Un millón de cobros de 0,10 no suman 100.000 | [`Money`](../backend/domain/model/src/main/java/co/com/corebank360/model/shared/Money.java) |
| [6 Límites](src/test/java/ejemplos/Episodio06LimitesTest.java) | Una caída borra 30 | [`ReactiveUnitOfWork`](../backend/infrastructure/driven-adapters/r2dbc-postgresql/src/main/java/co/com/corebank360/r2dbc/ReactiveUnitOfWork.java) |
| [7 Reactivo](src/test/java/ejemplos/Episodio07ReactivoTest.java) | La auditoría queda vacía; 20 clientes esperan en fila | [`ExecuteTransferUseCase`](../backend/domain/usecase/src/main/java/co/com/corebank360/usecase/transfer/ExecuteTransferUseCase.java), toda la cadena |
| [8 Outbox](src/test/java/ejemplos/Episodio08OutboxTest.java) | Una transferencia que nadie se entera de que existe | [`PublishOutboxUseCase`](../backend/domain/usecase/src/main/java/co/com/corebank360/usecase/event/PublishOutboxUseCase.java) |
| [9 Propiedad](src/test/java/ejemplos/Episodio09PropiedadTest.java) | Ana ve el saldo de Luis | [`AccountOwnership`](../backend/domain/usecase/src/main/java/co/com/corebank360/usecase/shared/AccountOwnership.java) |
| [10 Dos fechas](src/test/java/ejemplos/Episodio10DosFechasTest.java) | Falta un depósito en el saldo del martes | [`R2dbcLedgerRepository`](../backend/infrastructure/driven-adapters/r2dbc-postgresql/src/main/java/co/com/corebank360/r2dbc/R2dbcLedgerRepository.java), `balanceAt` |

Las pruebas `junior_…` pasan cuando el fallo ocurre: la prueba demuestra el error. Los episodios 11 y 12 no tienen ejemplo reducido porque necesitan volumen; se repiten con la [prueba de carga](../docs/carga.md) y las [consultas medidas](../docs/consultas.md).
