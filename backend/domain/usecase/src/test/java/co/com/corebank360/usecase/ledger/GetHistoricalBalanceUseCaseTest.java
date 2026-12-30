package co.com.corebank360.usecase.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.AccountNumber;
import co.com.corebank360.model.account.AccountStatus;
import co.com.corebank360.model.account.AccountType;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.CustomerStatus;
import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.ledger.HistoricalBalance;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.publisher.PublisherProbe;

class GetHistoricalBalanceUseCaseTest {
    private static final Instant NOW = Instant.parse("2026-12-30T10:15:30Z");
    private static final Instant LATER = NOW.plusMillis(1);
    private static final CustomerId ANA = CustomerId.next();
    private static final Account ACCOUNT = new Account(AccountId.next(), ANA, new AccountNumber("1000000001"),
            AccountType.SAVINGS, Money.COP, AccountStatus.ACTIVE, NOW);
    private static final HistoricalBalance BALANCE = new HistoricalBalance(new BigDecimal("-5.00"), Money.COP);

    private final CustomerRepository customers = mock();
    private final AccountRepository accounts = mock();
    private final LedgerRepository ledger = mock();
    private final UnitOfWork unitOfWork = new UnitOfWork() {
        @Override
        public <T> Mono<T> execute(Supplier<Mono<T>> work) {
            return work.get();
        }
    };
    private final GetHistoricalBalanceUseCase useCase = new GetHistoricalBalanceUseCase(unitOfWork, customers, accounts,
            ledger);

    @BeforeEach
    void anaHasAnAccount() {
        when(customers.findByIdentitySubject("ana")).thenReturn(Mono.just(new Customer(ANA, "ana",
                new DocumentNumber("CC", "1000001"), "Ana Ficticia", "ana@example.com", CustomerStatus.ACTIVE)));
        when(customers.findByIdentitySubject("luis")).thenReturn(Mono.empty());
        when(accounts.findById(ACCOUNT.id())).thenReturn(Mono.just(ACCOUNT));
        when(ledger.now(ACCOUNT.id())).thenReturn(Mono.just(NOW));
    }

    @Test
    void waitsForOngoingOperationsBeforeAdding() {
        PublisherProbe<Account> lock = PublisherProbe.of(Flux.just(ACCOUNT));
        when(accounts.lock(ACCOUNT.id(), ACCOUNT.id())).thenReturn(lock.flux());
        when(ledger.balanceAt(ACCOUNT.id(), Optional.of(NOW), Optional.empty())).thenAnswer(call -> {
            lock.assertWasSubscribed();
            return Mono.just(BALANCE);
        });

        assertEquals(BALANCE, useCase.get("ana", ACCOUNT.id(), Optional.of(NOW), Optional.empty()).block());
    }

    @Test
    void theFutureIsNotKnown() {
        assertFails(ErrorCode.INVALID_QUERY, "ana", Optional.of(LATER), Optional.empty());
        assertFails(ErrorCode.INVALID_QUERY, "ana", Optional.empty(), Optional.of(LATER));
    }

    @Test
    void someoneElsesAccountLooksMissing() {
        assertFails(ErrorCode.ACCOUNT_NOT_FOUND, "luis", Optional.empty(), Optional.empty());
    }

    private void assertFails(ErrorCode code, String subject, Optional<Instant> effectiveAt, Optional<Instant> knownAt) {
        var error = assertThrows(BusinessException.class,
                useCase.get(subject, ACCOUNT.id(), effectiveAt, knownAt)::block);
        assertEquals(code, error.code());
        verify(ledger, never()).balanceAt(any(), any(), any());
    }
}
