package co.com.corebank360.usecase.account;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.AccountNumber;
import co.com.corebank360.model.account.AccountNumberTakenException;
import co.com.corebank360.model.account.AccountStatus;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.idempotency.Fingerprint;
import co.com.corebank360.model.idempotency.gateways.IdempotencyRepository;
import co.com.corebank360.model.ledger.JournalEntry;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/** Abre una cuenta y registra su dinero inicial. La cuenta, su lugar en el ledger y el asiento nacen juntos. */
public class OpenAccountUseCase {
    private static final int MAX_NUMBER_RETRIES = 3;

    private final UnitOfWork unitOfWork;
    private final CustomerRepository customers;
    private final AccountRepository accounts;
    private final LedgerRepository ledger;
    private final IdempotencyRepository idempotency;
    private final Clock clock;

    public OpenAccountUseCase(UnitOfWork unitOfWork, CustomerRepository customers, AccountRepository accounts,
                              LedgerRepository ledger, IdempotencyRepository idempotency, Clock clock) {
        this.unitOfWork = unitOfWork;
        this.customers = customers;
        this.accounts = accounts;
        this.ledger = ledger;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    // Un número repetido anula la transacción en PostgreSQL. Por eso se repite completa, con otro número.
    public Mono<Account> open(OpenAccountCommand command) {
        return unitOfWork.execute(() -> requireActiveCustomer(command).then(Mono.defer(() -> openOnce(command))))
                .retryWhen(Retry.max(MAX_NUMBER_RETRIES)
                        .filter(AccountNumberTakenException.class::isInstance)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()));
    }

    private Mono<Void> requireActiveCustomer(OpenAccountCommand command) {
        return customers.findById(command.customer())
                .switchIfEmpty(fail(ErrorCode.CUSTOMER_NOT_FOUND, "El cliente no existe"))
                .flatMap(customer -> customer.isActive() ? Mono.empty()
                        : fail(ErrorCode.CUSTOMER_NOT_OPERATIONAL, "El cliente no está activo"));
    }

    private Mono<Account> openOnce(OpenAccountCommand command) {
        Fingerprint fingerprint = fingerprintOf(command);
        return idempotency.reserve(command.customer(), command.key(), fingerprint)
                .flatMap(isNew -> isNew ? create(command) : originalResult(command, fingerprint));
    }

    private Mono<Account> create(OpenAccountCommand command) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var account = new Account(AccountId.next(), command.customer(), AccountNumber.random(), command.type(),
                command.initialDeposit().currency(), AccountStatus.ACTIVE, now);
        return accounts.open(account)
                .then(ledger.openDeposit(account.id(), account.currency()))
                .then(Mono.defer(() -> fund(account.id(), command.initialDeposit())))
                .then(idempotency.complete(command.customer(), command.key(), account.id()))
                .thenReturn(account);
    }

    private Mono<Void> fund(AccountId account, Money deposit) {
        return deposit.isPositive()
                ? ledger.append(JournalEntry.opening(account, deposit)).then(accounts.credit(account, deposit))
                : Mono.empty();
    }

    private Mono<Account> originalResult(OpenAccountCommand command, Fingerprint fingerprint) {
        return idempotency.find(command.customer(), command.key())
                .flatMap(original -> original.fingerprint().equals(fingerprint)
                        ? accounts.findById(new AccountId(original.resultId()))
                        : fail(ErrorCode.IDEMPOTENCY_KEY_REUSED, "La clave ya se usó con otra solicitud"));
    }

    // El prefijo evita que una clave usada en una transferencia coincida con una apertura.
    private static Fingerprint fingerprintOf(OpenAccountCommand command) {
        return Fingerprint.of("open-account", command.type().name(),
                command.initialDeposit().amount().toPlainString(),
                command.initialDeposit().currency().getCurrencyCode());
    }

    private static <T> Mono<T> fail(ErrorCode code, String message) {
        return Mono.error(() -> new BusinessException(code, message));
    }
}
