package co.com.corebank360.r2dbc;

import static co.com.corebank360.r2dbc.TestBank.balanceOf;
import static co.com.corebank360.r2dbc.TestBank.count;
import static co.com.corebank360.r2dbc.TestBank.ledgerBalanceOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import co.com.corebank360.r2dbc.TestBank.Holder;
import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.AccountNumber;
import co.com.corebank360.model.account.AccountType;
import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.usecase.account.OpenAccountCommand;
import co.com.corebank360.usecase.account.OpenAccountUseCase;
import co.com.corebank360.usecase.customer.RegisterCustomerUseCase;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.stubbing.Answer;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Timeout(60)
class OpenAccountIntegrationTest {
    private static final TestBank BANK = new TestBank(Duration.ofSeconds(15));
    private static final AtomicInteger DOCUMENTS = new AtomicInteger(500_000);

    private final RegisterCustomerUseCase registration =
            new RegisterCustomerUseCase(new R2dbcCustomerRepository(BANK.database));
    private final R2dbcAccountRepository accounts = spy(new R2dbcAccountRepository(BANK.database));
    private final R2dbcLedgerRepository ledger = spy(new R2dbcLedgerRepository(BANK.database));
    private final R2dbcIdempotencyRepository idempotency = spy(new R2dbcIdempotencyRepository(BANK.database));
    private final OpenAccountUseCase useCase = new OpenAccountUseCase(new ReactiveUnitOfWork(BANK.transaction, new SimpleMeterRegistry()),
            new R2dbcCustomerRepository(BANK.database), accounts, ledger, idempotency, Clock.systemUTC());

    @AfterAll
    static void close() {
        BANK.pool.dispose();
    }

    @Test
    void theInitialMoneyComesFromFundingThroughAnOpeningEntry() {
        Holder ana = open(newCustomer(), "250.75", "con-fondos");

        assertEquals(new BigDecimal("250.75"), balanceOf(ana));
        assertEquals(new BigDecimal("250.75"), ledgerBalanceOf(ana));
        assertEquals(1, count("""
                journal_entry j JOIN ledger_entry d USING (journal_entry_id) JOIN ledger_account f USING (ledger_account_id)
                WHERE j.type = 'OPENING' AND f.kind = 'FUNDING' AND d.side = 'DEBIT' AND EXISTS (
                    SELECT FROM ledger_entry c JOIN ledger_account a USING (ledger_account_id)
                    WHERE c.journal_entry_id = j.journal_entry_id AND c.side = 'CREDIT' AND a.account_id = ?)
                """, ana.account().value()));
    }

    @Test
    void anAccountWithoutDepositHasNoEntryAndCanReceiveMoney() {
        Holder ana = open(newCustomer(), "100", "ana-abre-cuenta");
        Holder luis = open(newCustomer(), "0", "luis-abre-cuenta");
        assertEquals(new BigDecimal("0.00"), balanceOf(luis));
        assertEquals(0, count("ledger_entry JOIN ledger_account USING (ledger_account_id) WHERE account_id = ?",
                luis.account().value()));

        Transfer transfer = BANK.executeTransfer().execute(ana.sends("40", luis, "primera-transferencia")).block();

        assertTrue(transfer.isCompleted());
        assertEquals(new BigDecimal("40.00"), balanceOf(luis));
        assertEquals(0, balanceOf(luis).compareTo(ledgerBalanceOf(luis)));
    }

    @Test
    void openingWithTheSameKeyManyTimesAtOnceCreatesOneAccount() {
        Customer ana = newCustomer();
        var command = command(ana.id(), "100", "apertura-repetida");

        var results = Flux.range(0, 15).flatMap(i -> useCase.open(command), 15).collectList().block();

        assertEquals(15, results.size());
        assertEquals(1, new HashSet<>(results).size());
        assertEquals(1, count("account WHERE customer_id = ?", ana.id().value()));
        assertEquals(new BigDecimal("100.00"), balanceOf(new Holder("ana", results.getFirst().id())));
    }

    @Test
    void theSameKeyWithAnotherDepositFails() {
        Customer ana = newCustomer();
        open(ana, "100", "clave-de-apertura");
        assertFails(ErrorCode.IDEMPOTENCY_KEY_REUSED, useCase.open(command(ana.id(), "101", "clave-de-apertura")));
    }

    @Test
    void aTransferKeyCannotBeReusedToOpenAnAccount() {
        Customer ana = newCustomer();
        Holder source = open(ana, "100", "apertura-de-ana");
        Holder luis = open(newCustomer(), "0", "apertura-de-luis");
        BANK.executeTransfer().execute(source.sends("10", luis, "clave-compartida")).block();

        assertFails(ErrorCode.IDEMPOTENCY_KEY_REUSED, useCase.open(command(ana.id(), "10", "clave-compartida")));
    }

    enum Step { OPEN, OPEN_DEPOSIT, APPEND_ENTRY, CREDIT, COMPLETE_KEY }

    @ParameterizedTest
    @EnumSource(Step.class)
    void aFailureAtAnyStepLeavesNoHalfOpenedAccount(Step step) {
        Customer ana = newCustomer();
        var broken = new AtomicBoolean(true);
        Answer<Object> failure = call -> ((Mono<?>) call.callRealMethod()).then(Mono.defer(() -> broken.get()
                ? Mono.error(new IllegalStateException("falla inyectada")) : Mono.empty()));
        switch (step) {
            case OPEN -> doAnswer(failure).when(accounts).open(any());
            case OPEN_DEPOSIT -> doAnswer(failure).when(ledger).openDeposit(any(), any());
            case APPEND_ENTRY -> doAnswer(failure).when(ledger).append(any());
            case CREDIT -> doAnswer(failure).when(accounts).credit(any(), any());
            case COMPLETE_KEY -> doAnswer(failure).when(idempotency).complete(any(), any(), any(AccountId.class));
        }
        var command = command(ana.id(), "100", "falla-" + step);

        var error = useCase.open(command).materialize().block().getThrowable();

        assertEquals("falla inyectada", error.getMessage());
        assertEquals(0, count("account WHERE customer_id = ?", ana.id().value()));
        assertEquals(0, count("idempotency_record WHERE customer_id = ?", ana.id().value()));

        broken.set(false);
        Account account = useCase.open(command).block();
        assertEquals(new BigDecimal("100.00"), ledgerBalanceOf(new Holder("ana", account.id())));
    }

    @Test
    void aRepeatedAccountNumberIsReplacedByAnother() {
        Customer ana = newCustomer();
        Account existing = useCase.open(command(ana.id(), "0", "cuenta-existente")).block();
        var attempts = new AtomicInteger();
        doAnswer(call -> attempts.incrementAndGet() > 1 ? call.callRealMethod()
                : new R2dbcAccountRepository(BANK.database).open(withNumber(call.getArgument(0), existing.number())))
                .when(accounts).open(any());

        Account opened = useCase.open(command(ana.id(), "50", "numero-repetido")).block();

        assertEquals(2, attempts.get());
        assertFalse(existing.number().equals(opened.number()));
        assertEquals(new BigDecimal("50.00"), ledgerBalanceOf(new Holder("ana", opened.id())));
    }

    @Test
    void onlyAnActiveCustomerCanOpenAnAccount() {
        assertFails(ErrorCode.CUSTOMER_NOT_FOUND, useCase.open(command(CustomerId.next(), "0", "sin-cliente")));

        Customer ana = newCustomer();
        TestBank.owner.update("UPDATE customer SET status = 'BLOCKED' WHERE customer_id = ?", ana.id().value());
        assertFails(ErrorCode.CUSTOMER_NOT_OPERATIONAL, useCase.open(command(ana.id(), "0", "bloqueado")));
    }

    @Test
    void theSamePersonCannotRegisterTwiceEvenAtTheSameTime() {
        String number = String.valueOf(DOCUMENTS.incrementAndGet());
        var results = Flux.range(0, 10)
                .flatMap(i -> registration.register("copia-" + number + "-" + i, new DocumentNumber("CC", number),
                        "Ana Prueba", "ana@example.com").materialize(), 10)
                .filter(signal -> signal.isOnNext() || signal.isOnError())
                .collectList().block();

        assertEquals(1, results.stream().filter(signal -> signal.isOnNext()).count());
        for (var signal : results) {
            if (signal.isOnError()) {
                var error = (BusinessException) signal.getThrowable();
                assertEquals(ErrorCode.CUSTOMER_ALREADY_EXISTS, error.code());
                assertFalse(String.valueOf(error.getCause()).contains(number), "El error expone el documento");
            }
        }
    }

    private Holder open(Customer customer, String deposit, String key) {
        return new Holder(customer.identitySubject(), useCase.open(command(customer.id(), deposit, key)).block().id());
    }

    private Customer newCustomer() {
        String number = String.valueOf(DOCUMENTS.incrementAndGet());
        return registration.register("sub-" + number, new DocumentNumber("CC", number), "Persona Ficticia",
                "ficticia@example.com").block();
    }

    private static OpenAccountCommand command(CustomerId customer, String deposit, String key) {
        return new OpenAccountCommand(customer, new IdempotencyKey(key), AccountType.SAVINGS, Money.cop(deposit));
    }

    private static Account withNumber(Account account, AccountNumber number) {
        return new Account(account.id(), account.customerId(), number, account.type(), account.currency(),
                account.status(), account.createdAt());
    }

    private static void assertFails(ErrorCode expected, Mono<?> operation) {
        assertEquals(expected, assertThrows(BusinessException.class, operation::block).code());
    }
}
