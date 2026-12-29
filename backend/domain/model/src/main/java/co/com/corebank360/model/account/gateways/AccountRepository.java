package co.com.corebank360.model.account.gateways;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface AccountRepository {
    Mono<Account> findById(AccountId id);

    /** Bloquea ambas cuentas en un orden estable y devuelve su estado ya protegido (ADR-002). */
    Flux<Account> lock(AccountId first, AccountId second);

    /** Devuelve {@code false}, sin cambiar nada, si el saldo no alcanza (RN-04). */
    Mono<Boolean> debitIfSufficient(AccountId id, Money amount);

    Mono<Void> credit(AccountId id, Money amount);
}
