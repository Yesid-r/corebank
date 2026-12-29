package co.com.corebank360.usecase.transfer;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.event.TransferCompleted;
import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.idempotency.Fingerprint;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.idempotency.gateways.IdempotencyRepository;
import co.com.corebank360.model.ledger.JournalEntry;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import co.com.corebank360.model.transfer.RejectionReason;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.model.transfer.TransferOrder;
import co.com.corebank360.model.transfer.gateways.TransferRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import reactor.core.publisher.Mono;

/**
 * Mueve dinero entre dos cuentas. Todo se confirma junto o nada ocurre (RN-08).
 *
 * <p>Los pasos van en secuencia a propósito: comparten una conexión y el orden de los bloqueos importa.
 */
public class ExecuteTransferUseCase {
    private static final int ACCOUNTS_IN_A_TRANSFER = 2;

    private final UnitOfWork unitOfWork;
    private final CustomerRepository customers;
    private final AccountRepository accounts;
    private final IdempotencyRepository idempotency;
    private final TransferRepository transfers;
    private final LedgerRepository ledger;
    private final OutboxRepository outbox;
    private final Clock clock;

    public ExecuteTransferUseCase(UnitOfWork unitOfWork, CustomerRepository customers, AccountRepository accounts,
                                  IdempotencyRepository idempotency, TransferRepository transfers,
                                  LedgerRepository ledger, OutboxRepository outbox, Clock clock) {
        this.unitOfWork = unitOfWork;
        this.customers = customers;
        this.accounts = accounts;
        this.idempotency = idempotency;
        this.transfers = transfers;
        this.ledger = ledger;
        this.outbox = outbox;
        this.clock = clock;
    }

    public Mono<Transfer> execute(TransferCommand command) {
        return unitOfWork.execute(() -> authorize(command)
                .flatMap(customer -> executeOnce(customer.id(), command.key(), command.order())));
    }

    private Mono<Customer> authorize(TransferCommand command) {
        return customers.findByIdentitySubject(command.identitySubject())
                .switchIfEmpty(sourceNotFound())
                .flatMap(customer -> customer.isActive() ? Mono.just(customer)
                        : fail(ErrorCode.CUSTOMER_NOT_OPERATIONAL, "El cliente no está activo"))
                .flatMap(customer -> accounts.findById(command.order().source())
                        .filter(account -> account.belongsTo(customer.id()))
                        .switchIfEmpty(sourceNotFound())
                        .thenReturn(customer));
    }

    private Mono<Transfer> executeOnce(CustomerId customer, IdempotencyKey key, TransferOrder order) {
        Fingerprint fingerprint = fingerprintOf(order);
        return idempotency.reserve(customer, key, fingerprint)
                .flatMap(isNew -> isNew
                        ? moveMoney(order).flatMap(transfer ->
                                idempotency.complete(customer, key, transfer.id()).thenReturn(transfer))
                        : originalResult(customer, key, fingerprint));
    }

    private Mono<Transfer> originalResult(CustomerId customer, IdempotencyKey key, Fingerprint fingerprint) {
        return idempotency.find(customer, key)
                .flatMap(original -> original.fingerprint().equals(fingerprint)
                        ? transfers.findById(new TransferId(original.resultId()))
                        : fail(ErrorCode.IDEMPOTENCY_KEY_REUSED, "La clave ya se usó con otra solicitud"));
    }

    private Mono<Transfer> moveMoney(TransferOrder order) {
        return accounts.lock(order.source(), order.destination())
                .collectList()
                .flatMap(locked -> {
                    if (locked.size() < ACCOUNTS_IN_A_TRANSFER) {
                        return fail(ErrorCode.DESTINATION_NOT_FOUND, "La cuenta destino no existe");
                    }
                    return allActive(locked) ? debitAndCredit(order)
                            : reject(order, RejectionReason.ACCOUNT_NOT_OPERATIONAL);
                });
    }

    private Mono<Transfer> debitAndCredit(TransferOrder order) {
        return accounts.debitIfSufficient(order.source(), order.amount())
                .flatMap(debited -> debited ? creditAndRecord(order)
                        : reject(order, RejectionReason.INSUFFICIENT_FUNDS));
    }

    private Mono<Transfer> creditAndRecord(TransferOrder order) {
        Transfer transfer = Transfer.completed(order, now());
        var entry = JournalEntry.transfer(transfer.id(), order.source(), order.destination(), order.amount());
        var event = TransferCompleted.of(transfer.id(), order.source(), order.destination(), order.amount(),
                transfer.createdAt());
        return accounts.credit(order.destination(), order.amount())
                .then(transfers.save(transfer))
                .then(ledger.append(entry))
                .then(outbox.save(event))
                .thenReturn(transfer);
    }

    private Mono<Transfer> reject(TransferOrder order, RejectionReason reason) {
        Transfer transfer = Transfer.rejected(order, reason, now());
        return transfers.save(transfer).thenReturn(transfer);
    }

    private static boolean allActive(List<Account> accounts) {
        return accounts.stream().allMatch(Account::isActive);
    }

    // PostgreSQL guarda microsegundos. Sin truncar, un reintento devolvería una fecha distinta a la original.
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static Fingerprint fingerprintOf(TransferOrder order) {
        return Fingerprint.of(order.source().value().toString(), order.destination().value().toString(),
                order.amount().amount().toPlainString(), order.amount().currency().getCurrencyCode());
    }

    // La misma respuesta para "no existe" y "no es tuya": no revela qué cuentas existen.
    private static <T> Mono<T> sourceNotFound() {
        return fail(ErrorCode.SOURCE_ACCOUNT_NOT_FOUND, "La cuenta origen no existe");
    }

    private static <T> Mono<T> fail(ErrorCode code, String message) {
        return Mono.error(() -> new BusinessException(code, message));
    }
}
