package co.com.corebank360.usecase.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.AccountNumber;
import co.com.corebank360.model.account.AccountStatus;
import co.com.corebank360.model.account.AccountType;
import co.com.corebank360.model.account.Balance;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.CustomerStatus;
import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.ledger.EntrySide;
import co.com.corebank360.model.ledger.JournalEntryType;
import co.com.corebank360.model.ledger.Movement;
import co.com.corebank360.model.ledger.MovementPage;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.UuidV7;
import co.com.corebank360.usecase.account.GetBalanceUseCase;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class StatementUseCasesTest {
    private static final Instant NOW = Instant.parse("2026-12-29T10:15:30Z");
    private static final CustomerId ANA = CustomerId.next();
    private static final Account MINE = account(ANA);
    private static final Account SOMEONE_ELSES = account(CustomerId.next());

    private final CustomerRepository customers = mock();
    private final AccountRepository accounts = mock();
    private final LedgerRepository ledger = mock();
    private final GetBalanceUseCase getBalance = new GetBalanceUseCase(customers, accounts);
    private final ListMovementsUseCase listMovements = new ListMovementsUseCase(customers, accounts, ledger);

    @BeforeEach
    void anaHasOneAccount() {
        when(customers.findByIdentitySubject("ana")).thenReturn(Mono.just(customer(CustomerStatus.ACTIVE)));
        when(accounts.findById(any())).thenReturn(Mono.empty());
        when(accounts.findById(MINE.id())).thenReturn(Mono.just(MINE));
        when(accounts.findById(SOMEONE_ELSES.id())).thenReturn(Mono.just(SOMEONE_ELSES));
    }

    @Test
    void theOwnerSeesTheBalance() {
        var balance = new Balance(MINE.id(), Money.cop("20"), NOW);
        when(accounts.balanceOf(MINE.id())).thenReturn(Mono.just(balance));

        assertSame(balance, getBalance.get("ana", MINE.id()).block());
    }

    @Test
    void someoneElsesAccountLooksLikeOneThatDoesNotExist() {
        var others = assertThrows(BusinessException.class, getBalance.get("ana", SOMEONE_ELSES.id())::block);
        var missing = assertThrows(BusinessException.class, getBalance.get("ana", AccountId.next())::block);
        var movements = assertThrows(BusinessException.class, () -> list(SOMEONE_ELSES.id(), 20));

        assertEquals(ErrorCode.ACCOUNT_NOT_FOUND, others.code());
        assertEquals(missing.code() + missing.getMessage(), others.code() + others.getMessage());
        assertEquals(missing.code() + missing.getMessage(), movements.code() + movements.getMessage());
        verify(accounts, never()).balanceOf(any());
        verifyNoInteractions(ledger);
    }

    @Test
    void aBlockedCustomerSeesNothing() {
        when(customers.findByIdentitySubject("ana")).thenReturn(Mono.just(customer(CustomerStatus.BLOCKED)));

        var error = assertThrows(BusinessException.class, getBalance.get("ana", MINE.id())::block);
        assertEquals(ErrorCode.CUSTOMER_NOT_OPERATIONAL, error.code());
    }

    @Test
    void ifThereIsMoreItSaysWhereToContinue() {
        List<Movement> three = movements(3);
        when(ledger.movements(MINE.id(), Optional.empty(), 3)).thenReturn(Flux.fromIterable(three));

        var page = list(MINE.id(), 2);

        assertEquals(three.subList(0, 2), page.movements());
        assertEquals(Optional.of(three.get(1).id()), page.next());
    }

    @Test
    void aFullLastPageDoesNotPromiseAnother() {
        when(ledger.movements(MINE.id(), Optional.empty(), 3)).thenReturn(Flux.fromIterable(movements(2)));

        var page = list(MINE.id(), 2);

        assertEquals(2, page.movements().size());
        assertEquals(Optional.empty(), page.next());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 101})
    void rejectsAnUnreasonableSize(int size) {
        assertEquals(ErrorCode.INVALID_QUERY,
                assertThrows(BusinessException.class, () -> list(MINE.id(), size)).code());
        verifyNoInteractions(ledger);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 100})
    void acceptsTheLimits(int size) {
        when(ledger.movements(any(), any(), anyInt())).thenReturn(Flux.empty());

        assertEquals(List.of(), list(MINE.id(), size).movements());
    }

    private MovementPage list(AccountId account, int size) {
        return listMovements.list("ana", account, Optional.empty(), size).block();
    }

    private static List<Movement> movements(int count) {
        return IntStream.range(0, count).mapToObj(i -> new Movement(UuidV7.next(), JournalEntryType.OPENING,
                EntrySide.CREDIT, Money.cop("1"), Optional.empty(), NOW, NOW)).toList();
    }

    private static Account account(CustomerId owner) {
        return new Account(AccountId.next(), owner, AccountNumber.random(), AccountType.SAVINGS, Money.COP,
                AccountStatus.ACTIVE, NOW);
    }

    private static Customer customer(CustomerStatus status) {
        return new Customer(ANA, "ana", new DocumentNumber("CC", "1000001"), "Ana Prueba", "ana@example.com", status);
    }
}
