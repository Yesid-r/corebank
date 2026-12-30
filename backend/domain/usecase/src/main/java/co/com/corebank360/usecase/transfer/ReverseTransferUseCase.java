package co.com.corebank360.usecase.transfer;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.AccountStatus;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.event.TransferReversed;
import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.ledger.JournalEntry;
import co.com.corebank360.model.ledger.RecordedEntry;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import co.com.corebank360.model.transfer.Reversal;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.model.transfer.TransferOrder;
import co.com.corebank360.model.transfer.gateways.ReversalRepository;
import co.com.corebank360.model.transfer.gateways.TransferRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import reactor.core.publisher.Mono;

/**
 * Deshace una transferencia con un asiento inverso. Repetir la solicitud devuelve el reverso que ya existe: no hace
 * falta una clave de idempotencia, porque una transferencia se reversa una sola vez.
 *
 * <p>Funciona también con cuentas bloqueadas: es una corrección del banco, no una orden del cliente.
 */
public class ReverseTransferUseCase {
    private final UnitOfWork unitOfWork;
    private final TransferRepository transfers;
    private final ReversalRepository reversals;
    private final AccountRepository accounts;
    private final LedgerRepository ledger;
    private final OutboxRepository outbox;
    private final Clock clock;

    public ReverseTransferUseCase(UnitOfWork unitOfWork, TransferRepository transfers, ReversalRepository reversals,
                                  AccountRepository accounts, LedgerRepository ledger, OutboxRepository outbox,
                                  Clock clock) {
        this.unitOfWork = unitOfWork;
        this.transfers = transfers;
        this.reversals = reversals;
        this.accounts = accounts;
        this.ledger = ledger;
        this.outbox = outbox;
        this.clock = clock;
    }

    public Mono<Reversal> reverse(ReversalCommand command) {
        return unitOfWork.execute(() -> transfers.findById(command.transfer())
                .switchIfEmpty(fail(ErrorCode.TRANSFER_NOT_FOUND, "La transferencia no existe"))
                .flatMap(this::checkIsReversible)
                .flatMap(transfer -> ledger.entryOf(transfer.id())
                        .flatMap(original -> effectiveDate(transfer, original, command)
                                .flatMap(date -> reverseOnce(transfer, original.id(), date, command)))));
    }

    private Mono<Transfer> checkIsReversible(Transfer transfer) {
        if (!transfer.isCompleted()) {
            return fail(ErrorCode.TRANSFER_NOT_REVERSIBLE, "Una transferencia rechazada no movió dinero");
        }
        return Mono.just(transfer);
    }

    // El dinero no puede volver antes de haber salido, ni en el futuro. Las dos fechas límite son del ledger: la persona
    // las ve en el extracto. La de la transferencia la puso la aplicación y puede diferir en unos milisegundos.
    private Mono<Optional<Instant>> effectiveDate(Transfer transfer, RecordedEntry original, ReversalCommand command) {
        TransferOrder order = transfer.order();
        return Mono.justOrEmpty(command.effectiveAt())
                .flatMap(date -> ledger.now(order.source(), order.destination())
                        .filter(now -> !date.isAfter(now)
                                && !(date.isBefore(original.effectiveAt()) && date.isBefore(transfer.createdAt())))
                        .switchIfEmpty(fail(ErrorCode.INVALID_REVERSAL,
                                "La fecha debe estar entre la de la transferencia y ahora"))
                        .map(_ -> Optional.of(date.isBefore(original.effectiveAt()) ? original.effectiveAt() : date)))
                .defaultIfEmpty(Optional.empty());
    }

    // Se busca el reverso anterior con las cuentas ya bloqueadas. Antes, dos solicitudes a la vez verían que no existe.
    private Mono<Reversal> reverseOnce(Transfer transfer, UUID original, Optional<Instant> date,
                                       ReversalCommand command) {
        TransferOrder order = transfer.order();
        return accounts.lock(order.source(), order.destination())
                .collectList()
                .flatMap(locked -> reversals.findCompleted(transfer.id())
                        .switchIfEmpty(Mono.defer(() -> returnMoney(transfer, original, date, command, locked))));
    }

    private Mono<Reversal> returnMoney(Transfer transfer, UUID original, Optional<Instant> date, ReversalCommand command,
                                       List<Account> locked) {
        TransferOrder order = transfer.order();
        if (locked.stream().anyMatch(account -> account.status() == AccountStatus.CLOSED)) {
            return leaveForReview(command);
        }
        return accounts.debitIfSufficient(order.destination(), order.amount())
                .flatMap(debited -> debited ? creditAndRecord(transfer, original, date, command)
                        : leaveForReview(command));
    }

    private Mono<Reversal> creditAndRecord(Transfer transfer, UUID original, Optional<Instant> date,
                                           ReversalCommand command) {
        TransferOrder order = transfer.order();
        Reversal reversal = Reversal.completed(transfer.id(), command.reason(), command.requestedBy(), now());
        var event = TransferReversed.of(transfer.id(), reversal.id(), order.amount(), reversal.createdAt());
        var entry = JournalEntry.reversal(original, order.source(), order.destination(), order.amount(), date);
        return accounts.credit(order.source(), order.amount())
                .then(ledger.append(entry))
                .then(reversals.save(reversal))
                .then(outbox.save(event))
                .thenReturn(reversal);
    }

    private Mono<Reversal> leaveForReview(ReversalCommand command) {
        Reversal reversal = Reversal.needingReview(command.transfer(), command.reason(), command.requestedBy(), now());
        return reversals.save(reversal).thenReturn(reversal);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static <T> Mono<T> fail(ErrorCode code, String message) {
        return Mono.error(() -> new BusinessException(code, message));
    }
}
