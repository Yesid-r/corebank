package co.com.corebank360.usecase.ledger;

import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.ledger.MovementPage;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.usecase.shared.AccountOwnership;
import java.util.Optional;
import java.util.UUID;
import reactor.core.publisher.Mono;

public class ListMovementsUseCase {
    private static final int MAX_SIZE = 100;

    private final AccountOwnership ownership;
    private final LedgerRepository ledger;

    public ListMovementsUseCase(CustomerRepository customers, AccountRepository accounts, LedgerRepository ledger) {
        this.ownership = new AccountOwnership(customers, accounts);
        this.ledger = ledger;
    }

    /** {@code after} es el {@code next} de la página anterior, o vacío para empezar por lo más reciente. */
    public Mono<MovementPage> list(String identitySubject, AccountId account, Optional<UUID> after, int size) {
        if (size < 1 || size > MAX_SIZE) {
            return Mono.error(() -> new BusinessException(ErrorCode.INVALID_QUERY,
                    "El tamaño de la página debe estar entre 1 y " + MAX_SIZE));
        }
        return ownership.requireOwner(identitySubject, account,
                        () -> new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND, "La cuenta no existe"))
                .then(Mono.defer(() -> ledger.movements(account, after, size + 1).collectList()))
                .map(found -> MovementPage.of(found, size));
    }
}
