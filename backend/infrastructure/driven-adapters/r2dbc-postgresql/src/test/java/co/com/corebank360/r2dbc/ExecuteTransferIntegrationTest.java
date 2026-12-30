package co.com.corebank360.r2dbc;

import static co.com.corebank360.r2dbc.TestBank.balanceOf;
import static co.com.corebank360.r2dbc.TestBank.count;
import static co.com.corebank360.r2dbc.TestBank.ledgerBalanceOf;
import static co.com.corebank360.r2dbc.TestBank.openAccount;
import static co.com.corebank360.r2dbc.TestBank.owner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import co.com.corebank360.r2dbc.TestBank.Holder;
import co.com.corebank360.r2dbc.TestBank.Repositories;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.transfer.RejectionReason;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.usecase.transfer.ExecuteTransferUseCase;
import co.com.corebank360.usecase.transfer.TransferCommand;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

@Timeout(60)
class ExecuteTransferIntegrationTest {
    private static final TestBank BANK = new TestBank(Duration.ofSeconds(15));
    private static final TestBank IMPATIENT_BANK = new TestBank(Duration.ofMillis(200));

    private final ExecuteTransferUseCase useCase = BANK.executeTransfer();

    @AfterAll
    static void close() {
        BANK.pool.dispose();
        IMPATIENT_BANK.pool.dispose();
    }

    @Test
    void movesMoneyAndLeavesABalancedEntryAndOneEvent() {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");

        Transfer transfer = useCase.execute(ana.sends("80.50", luis, "mueve-dinero")).block();

        assertTrue(transfer.isCompleted());
        assertBalances("19.50", ana, "80.50", luis);
        assertEquals(2, count("ledger_entry JOIN journal_entry USING (journal_entry_id) WHERE transfer_id = ?",
                transfer.id().value()));
        assertEquals(1, count("outbox_event WHERE aggregate_id = ? AND payload ->> 'amount' = '80.50'",
                transfer.id().value()));
    }

    @Test
    void aRejectionIsStoredAndRepeatedEvenIfFundsArriveLater() {
        Holder ana = openAccount("10.00");
        Holder luis = openAccount("500.00");
        TransferCommand command = ana.sends("80", luis, "sin-fondos");

        Transfer first = useCase.execute(command).block();
        useCase.execute(luis.sends("200", ana, "llegan-fondos")).block();
        Transfer retry = useCase.execute(command).block();

        assertEquals(RejectionReason.INSUFFICIENT_FUNDS, first.rejectionReason());
        assertEquals(first, retry);
        assertEquals(0, count("journal_entry WHERE transfer_id = ?", first.id().value()));
        assertBalances("210.00", ana, "300.00", luis);
    }

    /** RN-04: el error clásico de leer y luego escribir aprobaría varios. */
    @Test
    void onlyOneOfManySimultaneousDebitsFits() {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");

        List<Transfer> results = simultaneously(20, i -> useCase.execute(ana.sends("80", luis, "debito-" + (100 + i))));

        assertEquals(1, results.stream().filter(Transfer::isCompleted).count());
        assertEquals(20, results.size());
        assertBalances("20.00", ana, "80.00", luis);
    }

    /** RN-07. */
    @Test
    void theSameKeySentManyTimesAtOnceMovesMoneyOnce() {
        Holder ana = openAccount("1000.00");
        Holder luis = openAccount("0");

        List<Transfer> results = simultaneously(20, i -> useCase.execute(ana.sends("80", luis, "misma-clave")));

        assertEquals(20, results.size());
        assertEquals(1, new HashSet<>(results).size());
        assertBalances("920.00", ana, "80.00", luis);
    }

    @Test
    void crossedTransfersNeitherDeadlockNorCreateMoney() {
        Holder ana = openAccount("1000.00");
        Holder luis = openAccount("1000.00");
        // Sin reintentos: si el orden de los bloqueos fallara, el deadlock llegaría hasta aquí.
        var repositories = BANK.repositories();
        var noRetries = new ExecuteTransferUseCase(new NoRetryUnitOfWork(BANK.transaction),
                new R2dbcCustomerRepository(BANK.database), repositories.accounts(), repositories.idempotency(),
                repositories.transfers(), repositories.ledger(), repositories.outbox(), java.time.Clock.systemUTC());

        // En un computador lento, 200 no caben en la espera máxima. El cliente repite con la misma clave, como en la API.
        List<Transfer> results = simultaneously(200, i -> noRetries.execute(i % 2 == 0
                        ? ana.sends("3", luis, "cruzada-" + i) : luis.sends("2", ana, "cruzada-" + i))
                .retryWhen(Retry.indefinitely().filter(error -> error instanceof BusinessException busy
                        && busy.code() == ErrorCode.ACCOUNT_BUSY)));

        assertTrue(results.stream().allMatch(Transfer::isCompleted));
        assertBalances("900.00", ana, "1100.00", luis);
    }

    @Test
    void aKeyCannotBeReusedForAnotherRequest() {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        useCase.execute(ana.sends("10", luis, "reutilizada")).block();

        assertFails(ErrorCode.IDEMPOTENCY_KEY_REUSED, useCase.execute(ana.sends("11", luis, "reutilizada")));
        assertBalances("90.00", ana, "10.00", luis);
    }

    @Test
    void anotherCustomersAccountCannotBeDebited() {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        var theft = new Holder(luis.subject(), ana.account()).sends("50", luis, "cuenta-ajena");

        assertFails(ErrorCode.SOURCE_ACCOUNT_NOT_FOUND, useCase.execute(theft));
        assertBalances("100.00", ana, "0.00", luis);
    }

    @Test
    void anAccountBlockedWhileTheTransferWaitsIsRejected() throws Exception {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        Transfer transfer = whileOwnerHolds("UPDATE account SET status = 'BLOCKED' WHERE account_id = ?", ana,
                () -> useCase.execute(ana.sends("50", luis, "bloqueo-en-curso")).toFuture()).get(20, TimeUnit.SECONDS);

        assertEquals(RejectionReason.ACCOUNT_NOT_OPERATIONAL, transfer.rejectionReason());
        assertBalances("100.00", ana, "0.00", luis);
    }

    enum Step { DEBIT, CREDIT, SAVE_TRANSFER, APPEND_ENTRY, SAVE_EVENT, COMPLETE_KEY }

    /** RN-08: se rompe un paso a la vez, después de que sus escrituras ya ocurrieron. */
    @ParameterizedTest
    @EnumSource(Step.class)
    void aFailureAtAnyStepLeavesNoTraceAndTheKeyCanBeRetried(Step step) {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        TransferCommand command = ana.sends("80", luis, "falla-" + step);

        var error = BANK.executeTransfer(failingAfter(step)).execute(command).materialize().block().getThrowable();

        assertEquals("falla inyectada", error.getMessage());
        assertBalances("100.00", ana, "0.00", luis);
        assertEquals(0, count("transfer WHERE source_account_id = ?", ana.account().value()));
        assertEquals(0, count("idempotency_record WHERE idem_key = ?", command.key().value()));
        assertEquals(0, count("outbox_event WHERE payload ->> 'sourceAccountId' = ?",
                ana.account().value().toString()));

        assertTrue(useCase.execute(command).block().isCompleted());
        assertBalances("20.00", ana, "80.00", luis);
    }

    @Test
    void aDisconnectedClientLeavesNoTrace() throws Exception {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        var reached = new CountDownLatch(1);
        Repositories repositories = spied();
        doAnswer(call -> ((Mono<?>) call.callRealMethod()).then(Mono.<Void>never().doOnSubscribe(s -> reached.countDown())))
                .when(repositories.outbox()).save(any());

        var subscription = BANK.executeTransfer(repositories).execute(ana.sends("80", luis, "se-desconecta")).subscribe();
        assertTrue(reached.await(20, TimeUnit.SECONDS));
        subscription.dispose();

        // La repetición espera a que la transacción cancelada suelte la clave.
        assertTrue(useCase.execute(ana.sends("80", luis, "se-desconecta")).block().isCompleted());
        assertBalances("20.00", ana, "80.00", luis);
    }

    @Test
    void aLockedAccountEndsInBusyInsteadOfWaitingForever() {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        var result = whileOwnerHolds("UPDATE account_balance SET version = version WHERE account_id = ?", ana,
                () -> IMPATIENT_BANK.executeTransfer().execute(ana.sends("50", luis, "cuenta-ocupada"))
                        .materialize().block());
        assertEquals(ErrorCode.ACCOUNT_BUSY, assertInstanceOf(BusinessException.class, result.getThrowable()).code());
    }

    @Test
    void aRepeatedRequestEndsInProgressWhileTheOriginalRuns() throws Exception {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        TransferCommand command = ana.sends("50", luis, "original-en-curso");
        var reached = new CountDownLatch(1);
        Repositories repositories = spied();
        doAnswer(call -> ((Mono<?>) call.callRealMethod()).then(Mono.<Void>never().doOnSubscribe(s -> reached.countDown())))
                .when(repositories.outbox()).save(any());
        var original = BANK.executeTransfer(repositories).execute(command).subscribe();
        try {
            assertTrue(reached.await(20, TimeUnit.SECONDS));
            assertFails(ErrorCode.OPERATION_IN_PROGRESS, IMPATIENT_BANK.executeTransfer().execute(command));
        } finally {
            original.dispose();
        }
    }

    private static List<Transfer> simultaneously(int times, java.util.function.IntFunction<Mono<Transfer>> operation) {
        return Flux.range(0, times).flatMap(operation::apply, times).collectList().block();
    }

    private static void assertFails(ErrorCode expected, Mono<Transfer> operation) {
        assertEquals(expected, assertThrows(BusinessException.class, operation::block).code());
    }

    /** Cada saldo se compara con el esperado y también con el que resulta de sumar el ledger. */
    private static void assertBalances(String expectedFirst, Holder first, String expectedSecond, Holder second) {
        assertEquals(new BigDecimal(expectedFirst), balanceOf(first));
        assertEquals(new BigDecimal(expectedSecond), balanceOf(second));
        assertEquals(0, balanceOf(first).compareTo(ledgerBalanceOf(first)));
        assertEquals(0, balanceOf(second).compareTo(ledgerBalanceOf(second)));
    }

    /** Ejecuta la acción mientras otra transacción retiene la cuenta, y confirma esa transacción después. */
    private static <T> T whileOwnerHolds(String update, Holder holder, java.util.function.Supplier<T> action) {
        return owner.execute((java.sql.Connection connection) -> {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement(update)) {
                statement.setObject(1, holder.account().value());
                statement.executeUpdate();
                T result = action.get();
                awaitSomeoneWaitingOrDone(result);
                return result;
            } finally {
                connection.commit();
                connection.setAutoCommit(true);
            }
        });
    }

    private static void awaitSomeoneWaitingOrDone(Object result) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (result instanceof java.util.concurrent.Future<?> future && !future.isDone()
                && count("pg_stat_activity WHERE usename = 'corebank_api' AND wait_event_type = 'Lock'") == 0) {
            assertTrue(System.nanoTime() < deadline, "Nadie llegó a esperar el bloqueo");
            Thread.onSpinWait();
        }
    }

    private static Repositories spied() {
        Repositories real = BANK.repositories();
        return new Repositories(spy(real.accounts()), spy(real.idempotency()), spy(real.transfers()),
                spy(real.ledger()), spy(real.outbox()));
    }

    private static Repositories failingAfter(Step step) {
        Repositories r = spied();
        org.mockito.stubbing.Answer<Object> failure = call -> ((Mono<?>) call.callRealMethod())
                .then(Mono.error(new IllegalStateException("falla inyectada")));
        switch (step) {
            case DEBIT -> doAnswer(failure).when(r.accounts()).debitIfSufficient(any(), any());
            case CREDIT -> doAnswer(failure).when(r.accounts()).credit(any(), any());
            case SAVE_TRANSFER -> doAnswer(failure).when(r.transfers()).save(any());
            case APPEND_ENTRY -> doAnswer(failure).when(r.ledger()).append(any());
            case SAVE_EVENT -> doAnswer(failure).when(r.outbox()).save(any());
            case COMPLETE_KEY -> doAnswer(failure).when(r.idempotency()).complete(any(), any(), any(TransferId.class));
        }
        return r;
    }

    private record NoRetryUnitOfWork(org.springframework.transaction.reactive.TransactionalOperator transaction)
            implements co.com.corebank360.model.shared.gateways.UnitOfWork {
        @Override
        public <T> Mono<T> execute(java.util.function.Supplier<Mono<T>> work) {
            return Mono.defer(work).as(transaction::transactional);
        }
    }
}
