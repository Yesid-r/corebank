package co.com.corebank360.usecase.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.idempotency.Fingerprint;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.idempotency.IdempotencyRecord;
import co.com.corebank360.model.idempotency.gateways.IdempotencyRepository;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import co.com.corebank360.model.transfer.RejectionReason;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.model.transfer.TransferOrder;
import co.com.corebank360.model.transfer.gateways.TransferRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class ExecuteTransferUseCaseTest {
    private static final Instant NOW = Instant.parse("2026-12-29T10:15:30.123456789Z");
    private static final CustomerId ANA = CustomerId.next();
    private static final Account SOURCE = account(ANA, AccountStatus.ACTIVE);
    private static final Account DESTINATION = account(CustomerId.next(), AccountStatus.ACTIVE);
    private static final TransferOrder ORDER = new TransferOrder(SOURCE.id(), DESTINATION.id(), Money.cop("80"));
    private static final TransferCommand COMMAND =
            new TransferCommand("ana", new IdempotencyKey("clave-0001"), ORDER);

    private final CustomerRepository customers = mock();
    private final AccountRepository accounts = mock();
    private final IdempotencyRepository idempotency = mock();
    private final TransferRepository transfers = mock();
    private final LedgerRepository ledger = mock();
    private final OutboxRepository outbox = mock();
    private final UnitOfWork unitOfWork = new UnitOfWork() {
        @Override
        public <T> Mono<T> execute(Supplier<Mono<T>> work) {
            return work.get();
        }
    };
    private final ExecuteTransferUseCase useCase = new ExecuteTransferUseCase(unitOfWork, customers, accounts,
            idempotency, transfers, ledger, outbox, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void everythingAllowsTheTransfer() {
        when(customers.findByIdentitySubject("ana")).thenReturn(Mono.just(customer(CustomerStatus.ACTIVE)));
        when(accounts.findById(SOURCE.id())).thenReturn(Mono.just(SOURCE));
        when(accounts.lock(SOURCE.id(), DESTINATION.id())).thenReturn(Flux.just(SOURCE, DESTINATION));
        when(accounts.debitIfSufficient(any(), any())).thenReturn(Mono.just(true));
        when(accounts.credit(any(), any())).thenReturn(Mono.empty());
        when(idempotency.reserve(any(), any(), any())).thenReturn(Mono.just(true));
        when(idempotency.complete(any(), any(), any(TransferId.class))).thenReturn(Mono.empty());
        when(transfers.save(any())).thenReturn(Mono.empty());
        when(ledger.append(any())).thenReturn(Mono.empty());
        when(outbox.save(any())).thenReturn(Mono.empty());
    }

    @Test
    void reservesTheKeyThenLocksThenMovesMoney() {
        Transfer transfer = useCase.execute(COMMAND).block();

        assertEquals(Instant.parse("2026-12-29T10:15:30.123456Z"), transfer.createdAt());
        var order = inOrder(idempotency, accounts, ledger, outbox);
        order.verify(idempotency).reserve(any(), any(), any());
        order.verify(accounts).lock(SOURCE.id(), DESTINATION.id());
        order.verify(accounts).debitIfSufficient(SOURCE.id(), ORDER.amount());
        order.verify(accounts).credit(DESTINATION.id(), ORDER.amount());
        order.verify(idempotency).complete(ANA, COMMAND.key(), transfer.id());
        verify(ledger).append(any());
        verify(outbox).save(any());
    }

    @Test
    void withoutFundsItIsRejectedAndNothingIsPosted() {
        when(accounts.debitIfSufficient(any(), any())).thenReturn(Mono.just(false));

        Transfer transfer = useCase.execute(COMMAND).block();

        assertEquals(RejectionReason.INSUFFICIENT_FUNDS, transfer.rejectionReason());
        verify(accounts, never()).credit(any(), any());
        verifyNoInteractions(ledger, outbox);
        verify(idempotency).complete(ANA, COMMAND.key(), transfer.id());
    }

    @Test
    void aBlockedDestinationIsRejectedBeforeDebiting() {
        var blocked = new Account(DESTINATION.id(), DESTINATION.customerId(), DESTINATION.number(),
                DESTINATION.type(), DESTINATION.currency(), AccountStatus.BLOCKED, DESTINATION.createdAt());
        when(accounts.lock(any(), any())).thenReturn(Flux.just(SOURCE, blocked));

        assertEquals(RejectionReason.ACCOUNT_NOT_OPERATIONAL, useCase.execute(COMMAND).block().rejectionReason());
        verify(accounts, never()).debitIfSufficient(any(), any());
    }

    @Test
    void someoneElsesAccountLooksLikeAMissingOne() {
        var foreign = account(CustomerId.next(), AccountStatus.ACTIVE);
        when(accounts.findById(SOURCE.id())).thenReturn(Mono.just(foreign));
        String foreignMessage = assertFails(ErrorCode.SOURCE_ACCOUNT_NOT_FOUND);

        when(accounts.findById(SOURCE.id())).thenReturn(Mono.empty());
        assertEquals(foreignMessage, assertFails(ErrorCode.SOURCE_ACCOUNT_NOT_FOUND));
        verifyNoInteractions(idempotency);
    }

    @Test
    void aBlockedCustomerCannotTransfer() {
        when(customers.findByIdentitySubject("ana")).thenReturn(Mono.just(customer(CustomerStatus.BLOCKED)));
        assertFails(ErrorCode.CUSTOMER_NOT_OPERATIONAL);
    }

    @Test
    void aMissingDestinationFailsInsteadOfBeingStored() {
        when(accounts.lock(any(), any())).thenReturn(Flux.just(SOURCE));
        assertFails(ErrorCode.DESTINATION_NOT_FOUND);
        verifyNoInteractions(transfers);
    }

    @Test
    void aRepeatedRequestReturnsTheOriginalResult() {
        Transfer original = useCase.execute(COMMAND).block();
        var fingerprint = org.mockito.ArgumentCaptor.forClass(Fingerprint.class);
        verify(idempotency).reserve(any(), any(), fingerprint.capture());
        when(idempotency.reserve(any(), any(), any())).thenReturn(Mono.just(false));
        when(idempotency.find(ANA, COMMAND.key())).thenReturn(Mono.just(
                new IdempotencyRecord(ANA, COMMAND.key(), fingerprint.getValue(), original.id().value())));
        when(transfers.findById(original.id())).thenReturn(Mono.just(original));

        assertEquals(original, useCase.execute(COMMAND).block());
        verify(accounts).lock(any(), any());
    }

    @Test
    void theSameKeyWithAnotherRequestFails() {
        when(idempotency.reserve(any(), any(), any())).thenReturn(Mono.just(false));
        when(idempotency.find(ANA, COMMAND.key())).thenReturn(Mono.just(
                new IdempotencyRecord(ANA, COMMAND.key(), Fingerprint.of("otra"), TransferId.next().value())));
        assertFails(ErrorCode.IDEMPOTENCY_KEY_REUSED);
    }

    private String assertFails(ErrorCode expected) {
        var signal = useCase.execute(COMMAND).materialize().block();
        var error = assertInstanceOf(BusinessException.class, signal.getThrowable());
        assertEquals(expected, error.code());
        return error.getMessage();
    }

    private static Customer customer(CustomerStatus status) {
        return new Customer(ANA, "ana", new DocumentNumber("CC", "1000000001"), "Ana Prueba", "ana@example.com", status);
    }

    private static Account account(CustomerId owner, AccountStatus status) {
        return new Account(AccountId.next(), owner, new AccountNumber("1000000001"), AccountType.SAVINGS,
                Money.COP, status, NOW);
    }
}
