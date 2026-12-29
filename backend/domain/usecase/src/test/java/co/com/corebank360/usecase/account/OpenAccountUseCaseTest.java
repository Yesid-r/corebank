package co.com.corebank360.usecase.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.AccountNumber;
import co.com.corebank360.model.account.AccountNumberTakenException;
import co.com.corebank360.model.account.AccountStatus;
import co.com.corebank360.model.account.AccountType;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.CustomerStatus;
import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.idempotency.Fingerprint;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.idempotency.IdempotencyRecord;
import co.com.corebank360.model.idempotency.gateways.IdempotencyRepository;
import co.com.corebank360.model.ledger.JournalEntryType;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

class OpenAccountUseCaseTest {
    private static final Instant NOW = Instant.parse("2026-12-29T10:15:30.123456789Z");
    private static final CustomerId ANA = CustomerId.next();
    private static final IdempotencyKey KEY = new IdempotencyKey("clave-0001");
    private static final Money DEPOSIT = Money.cop("500");

    private final CustomerRepository customers = mock();
    private final AccountRepository accounts = mock();
    private final LedgerRepository ledger = mock();
    private final IdempotencyRepository idempotency = mock();
    private final UnitOfWork unitOfWork = new UnitOfWork() {
        @Override
        public <T> Mono<T> execute(Supplier<Mono<T>> work) {
            return Mono.defer(work);
        }
    };
    private final OpenAccountUseCase useCase = new OpenAccountUseCase(unitOfWork, customers, accounts, ledger,
            idempotency, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void everythingAllowsTheOpening() {
        when(customers.findById(ANA)).thenReturn(Mono.just(customer(CustomerStatus.ACTIVE)));
        when(idempotency.reserve(any(), any(), any())).thenReturn(Mono.just(true));
        when(idempotency.complete(any(), any(), any(AccountId.class))).thenReturn(Mono.empty());
        when(accounts.open(any())).thenReturn(Mono.empty());
        when(accounts.credit(any(), any())).thenReturn(Mono.empty());
        when(ledger.openDeposit(any(), any())).thenReturn(Mono.empty());
        when(ledger.append(any())).thenReturn(Mono.empty());
    }

    @Test
    void opensTheAccountAndRecordsItsMoneyInTheLedger() {
        Account account = open(DEPOSIT);

        assertEquals(ANA, account.customerId());
        assertEquals(Instant.parse("2026-12-29T10:15:30.123456Z"), account.createdAt());
        verify(accounts).open(account);
        verify(ledger).openDeposit(account.id(), Money.COP);
        verify(ledger).append(argThat(entry -> entry.type() == JournalEntryType.OPENING));
        verify(accounts).credit(account.id(), DEPOSIT);
        verify(idempotency).complete(ANA, KEY, account.id());
    }

    @Test
    void anAccountWithoutMoneyHasNoEntry() {
        open(Money.cop("0"));

        verify(ledger, never()).append(any());
        verify(accounts, never()).credit(any(), any());
    }

    @Test
    void anUnknownCustomerCannotOpenAnAccount() {
        when(customers.findById(ANA)).thenReturn(Mono.empty());

        assertFailsWith(ErrorCode.CUSTOMER_NOT_FOUND);
        verifyNoInteractions(accounts, ledger, idempotency);
    }

    @Test
    void aBlockedCustomerCannotOpenAnAccount() {
        when(customers.findById(ANA)).thenReturn(Mono.just(customer(CustomerStatus.BLOCKED)));

        assertFailsWith(ErrorCode.CUSTOMER_NOT_OPERATIONAL);
        verifyNoInteractions(accounts, ledger, idempotency);
    }

    @Test
    void aRepeatedRequestReturnsTheOriginalAccount() {
        Account original = open(DEPOSIT);
        var fingerprint = ArgumentCaptor.forClass(Fingerprint.class);
        verify(idempotency).reserve(any(), any(), fingerprint.capture());
        aPreviousRequest(fingerprint.getValue(), original);

        assertSame(original, open(DEPOSIT));
        verify(accounts, times(1)).open(any());
    }

    @Test
    void theSameKeyWithAnotherAmountIsRejected() {
        Account original = open(Money.cop("499"));
        var fingerprint = ArgumentCaptor.forClass(Fingerprint.class);
        verify(idempotency).reserve(any(), any(), fingerprint.capture());
        aPreviousRequest(fingerprint.getValue(), original);

        assertFailsWith(ErrorCode.IDEMPOTENCY_KEY_REUSED);
    }

    @Test
    void aTakenNumberIsReplacedByAnother() {
        when(accounts.open(any())).thenReturn(Mono.error(new AccountNumberTakenException()), Mono.empty());

        open(DEPOSIT);

        var attempts = ArgumentCaptor.forClass(Account.class);
        verify(accounts, times(2)).open(attempts.capture());
        assertNotEquals(attempts.getAllValues().get(0).number(), attempts.getAllValues().get(1).number());
    }

    @Test
    void givesUpAfterThreeRetries() {
        when(accounts.open(any())).thenReturn(Mono.error(new AccountNumberTakenException()));

        assertThrows(AccountNumberTakenException.class, () -> open(DEPOSIT));
        verify(accounts, times(4)).open(any());
    }

    @Test
    void anotherFailureIsNotRetried() {
        when(accounts.open(any())).thenReturn(Mono.error(new IllegalStateException("sin conexión")));

        assertThrows(IllegalStateException.class, () -> open(DEPOSIT));
        verify(accounts, times(1)).open(any());
    }

    @Test
    void onlyColombianPesosAreAccepted() {
        var dollars = new Money(new BigDecimal("10"), Currency.getInstance("USD"));

        var error = assertThrows(BusinessException.class, () -> open(dollars));
        assertEquals(ErrorCode.INVALID_ACCOUNT, error.code());
    }

    private Account open(Money deposit) {
        return useCase.open(new OpenAccountCommand(ANA, KEY, AccountType.SAVINGS, deposit)).block();
    }

    private void assertFailsWith(ErrorCode code) {
        assertEquals(code, assertThrows(BusinessException.class, () -> open(DEPOSIT)).code());
    }

    private void aPreviousRequest(Fingerprint fingerprint, Account account) {
        when(idempotency.reserve(any(), any(), any())).thenReturn(Mono.just(false));
        when(idempotency.find(ANA, KEY)).thenReturn(
                Mono.just(new IdempotencyRecord(ANA, KEY, fingerprint, account.id().value())));
        when(accounts.findById(account.id())).thenReturn(Mono.just(account));
    }

    private static Customer customer(CustomerStatus status) {
        return new Customer(ANA, "ana", new DocumentNumber("CC", "1000001"), "Ana Prueba", "ana@example.com", status);
    }
}
