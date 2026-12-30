package co.com.corebank360.usecase.ledger;

import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.ledger.HistoricalBalance;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import co.com.corebank360.usecase.shared.AccountOwnership;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;
import reactor.core.publisher.Mono;

/** Responde dos preguntas distintas: qué saldo había en una fecha, y qué saldo creía el banco que había (RN-09). */
public class GetHistoricalBalanceUseCase {
    private final UnitOfWork unitOfWork;
    private final AccountOwnership ownership;
    private final AccountRepository accounts;
    private final LedgerRepository ledger;

    public GetHistoricalBalanceUseCase(UnitOfWork unitOfWork, CustomerRepository customers, AccountRepository accounts,
                                       LedgerRepository ledger) {
        this.unitOfWork = unitOfWork;
        this.ownership = new AccountOwnership(customers, accounts);
        this.accounts = accounts;
        this.ledger = ledger;
    }

    public Mono<HistoricalBalance> get(String identitySubject, AccountId account, Optional<Instant> effectiveAt,
                                       Optional<Instant> knownAt) {
        return ownership.requireOwner(identitySubject, account,
                        () -> new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND, "La cuenta no existe"))
                .then(Mono.defer(() -> rejectTheFuture(account, effectiveAt, knownAt)))
                .then(Mono.defer(() -> waitForOngoingOperations(account)))
                .then(Mono.defer(() -> ledger.balanceAt(account, effectiveAt, knownAt)));
    }

    private Mono<Void> rejectTheFuture(AccountId account, Optional<Instant> effectiveAt, Optional<Instant> knownAt) {
        return ledger.now(account)
                .filter(now -> Stream.of(effectiveAt, knownAt).flatMap(Optional::stream)
                        .anyMatch(date -> date.isAfter(now)))
                .flatMap(_ -> Mono.error(() -> new BusinessException(ErrorCode.INVALID_QUERY,
                        "La fecha no puede ser futura")));
    }

    // Una transferencia en curso ya tiene fecha pero todavía no se ve. Sin esperarla, la misma pregunta podría dar
    // otra respuesta un segundo después. El bloqueo se suelta enseguida: la suma no detiene a nadie.
    private Mono<Void> waitForOngoingOperations(AccountId account) {
        return unitOfWork.execute(() -> accounts.lock(account, account).then());
    }
}
