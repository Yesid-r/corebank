package co.com.corebank360.usecase.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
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
import co.com.corebank360.model.event.TransferReversed;
import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.ledger.LedgerLine;
import co.com.corebank360.model.ledger.RecordedEntry;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.UuidV7;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import co.com.corebank360.model.transfer.RejectionReason;
import co.com.corebank360.model.transfer.Reversal;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.model.transfer.TransferOrder;
import co.com.corebank360.model.transfer.gateways.ReversalRepository;
import co.com.corebank360.model.transfer.gateways.TransferRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.publisher.PublisherProbe;

class ReverseTransferUseCaseTest {
    private static final Instant SENT = Instant.parse("2026-12-29T10:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-30T10:15:30.123456789Z");
    // El reloj de PostgreSQL va adelantado respecto al de la aplicación.
    private static final Instant RECORDED = SENT.plusMillis(90);
    private static final Instant LEDGER_NOW = Instant.parse("2026-12-30T10:15:30.213456Z");
    private static final Account SOURCE = account(AccountStatus.ACTIVE);
    private static final Account DESTINATION = account(AccountStatus.BLOCKED);
    private static final TransferOrder ORDER = new TransferOrder(SOURCE.id(), DESTINATION.id(), Money.cop("80"));
    private static final Transfer TRANSFER = Transfer.completed(ORDER, SENT);
    private static final UUID ORIGINAL_ENTRY = UuidV7.next();

    private final TransferRepository transfers = mock();
    private final ReversalRepository reversals = mock();
    private final AccountRepository accounts = mock();
    private final LedgerRepository ledger = mock();
    private final OutboxRepository outbox = mock();
    private final PublisherProbe<Void> credited = PublisherProbe.empty();
    private final PublisherProbe<Void> recorded = PublisherProbe.empty();
    private final PublisherProbe<Void> saved = PublisherProbe.empty();
    private final PublisherProbe<Void> announced = PublisherProbe.empty();
    private final UnitOfWork unitOfWork = new UnitOfWork() {
        @Override
        public <T> Mono<T> execute(Supplier<Mono<T>> work) {
            return work.get();
        }
    };
    private final ReverseTransferUseCase useCase = new ReverseTransferUseCase(unitOfWork, transfers, reversals,
            accounts, ledger, outbox, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void everythingAllowsTheReversal() {
        when(transfers.findById(TRANSFER.id())).thenReturn(Mono.just(TRANSFER));
        when(accounts.lock(SOURCE.id(), DESTINATION.id())).thenReturn(Flux.just(SOURCE, DESTINATION));
        when(reversals.findCompleted(TRANSFER.id())).thenReturn(Mono.empty());
        when(accounts.debitIfSufficient(DESTINATION.id(), ORDER.amount())).thenReturn(Mono.just(true));
        when(accounts.credit(SOURCE.id(), ORDER.amount())).thenReturn(credited.mono());
        when(ledger.entryOf(TRANSFER.id())).thenReturn(Mono.just(new RecordedEntry(ORIGINAL_ENTRY, RECORDED)));
        when(ledger.now(SOURCE.id(), DESTINATION.id())).thenReturn(Mono.just(LEDGER_NOW));
        when(ledger.append(any())).thenReturn(recorded.mono());
        when(reversals.save(any())).thenReturn(saved.mono());
        when(outbox.save(any())).thenReturn(announced.mono());
    }

    @Test
    void returnsTheMoneyWithAnOppositeEntry() {
        Reversal reversal = reverse(Optional.of(RECORDED.plusMillis(1)));

        assertTrue(reversal.isCompleted());
        assertEquals(Instant.parse("2026-12-30T10:15:30.123456Z"), reversal.createdAt());
        for (var step : List.of(credited, recorded, saved, announced)) {
            step.assertWasSubscribed();
        }
        verify(ledger).append(argThat(entry -> entry.reverses().equals(Optional.of(ORIGINAL_ENTRY))
                && entry.effectiveAt().equals(Optional.of(RECORDED.plusMillis(1)))
                && entry.lines().equals(List.of(LedgerLine.debit(DESTINATION.id(), ORDER.amount()),
                        LedgerLine.credit(SOURCE.id(), ORDER.amount())))));
        verify(outbox).save(argThat(event -> event instanceof TransferReversed reversed
                && reversed.reversalId().equals(reversal.id()) && reversed.aggregateId().equals(TRANSFER.id().value())));
    }

    @Test
    void looksForAPreviousReversalOnlyAfterLocking() {
        var previous = Reversal.completed(TRANSFER.id(), "Duplicada", "eva", NOW);
        when(reversals.findCompleted(TRANSFER.id())).thenReturn(Mono.just(previous));

        assertEquals(previous, reverse(Optional.empty()));

        var order = inOrder(accounts, reversals);
        order.verify(accounts).lock(any(), any());
        order.verify(reversals).findCompleted(any());
        verify(accounts, never()).debitIfSufficient(any(), any());
    }

    @Test
    void withoutFundsItIsLeftForReview() {
        when(accounts.debitIfSufficient(any(), any())).thenReturn(Mono.just(false));

        assertFalse(reverse(Optional.empty()).isCompleted());

        saved.assertWasSubscribed();
        verify(accounts, never()).credit(any(), any());
        verifyNoInteractions(outbox);
    }

    @Test
    void aClosedAccountIsLeftForReview() {
        when(accounts.lock(any(), any())).thenReturn(Flux.just(SOURCE, account(AccountStatus.CLOSED)));

        assertFalse(reverse(Optional.empty()).isCompleted());

        saved.assertWasSubscribed();
        verify(accounts, never()).debitIfSufficient(any(), any());
    }

    @Test
    void aTransferThatDoesNotExistOrMovedNothingCannotBeReversed() {
        when(transfers.findById(TRANSFER.id())).thenReturn(Mono.empty());
        assertFails(ErrorCode.TRANSFER_NOT_FOUND, Optional.empty());

        when(transfers.findById(TRANSFER.id()))
                .thenReturn(Mono.just(Transfer.rejected(ORDER, RejectionReason.INSUFFICIENT_FUNDS, SENT)));
        assertFails(ErrorCode.TRANSFER_NOT_REVERSIBLE, Optional.empty());
    }

    @Test
    void theDateGoesFromTheTransferUntilNow() {
        assertFails(ErrorCode.INVALID_REVERSAL, Optional.of(SENT.minusNanos(1000)));
        assertFails(ErrorCode.INVALID_REVERSAL, Optional.of(LEDGER_NOW.plusNanos(1000)));
        assertTrue(reverse(Optional.of(LEDGER_NOW)).isCompleted());
    }

    @Test
    void theDateOfTheTransferNeverPutsTheReversalBeforeItsEntry() {
        assertTrue(reverse(Optional.of(SENT)).isCompleted());
        verify(ledger).append(argThat(entry -> entry.effectiveAt().equals(Optional.of(RECORDED))));
    }

    @Test
    void theDateOfTheEntryIsValidEvenIfTheApplicationClockIsAhead() {
        Instant earlier = SENT.minusMillis(90);
        when(ledger.entryOf(TRANSFER.id())).thenReturn(Mono.just(new RecordedEntry(ORIGINAL_ENTRY, earlier)));

        assertTrue(reverse(Optional.of(earlier)).isCompleted());
        verify(ledger).append(argThat(entry -> entry.effectiveAt().equals(Optional.of(earlier))));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 501})
    void theReasonIsRequiredAndShort(int length) {
        String reason = "x".repeat(length);
        var error = assertThrows(BusinessException.class,
                () -> new ReversalCommand(TRANSFER.id(), reason, "eva", Optional.empty()));
        assertEquals(ErrorCode.INVALID_REVERSAL, error.code());
        assertEquals(500, new ReversalCommand(TRANSFER.id(), "x".repeat(500), "eva", Optional.empty()).reason().length());
    }

    private Reversal reverse(Optional<Instant> effectiveAt) {
        return useCase.reverse(new ReversalCommand(TRANSFER.id(), "Duplicada", "eva", effectiveAt)).block();
    }

    private void assertFails(ErrorCode code, Optional<Instant> effectiveAt) {
        assertEquals(code, assertThrows(BusinessException.class, () -> reverse(effectiveAt)).code());
        verify(accounts, never()).lock(any(), any());
    }

    private static Account account(AccountStatus status) {
        return new Account(AccountId.next(), CustomerId.next(), new AccountNumber("1000000001"), AccountType.SAVINGS,
                Money.COP, status, SENT);
    }
}
