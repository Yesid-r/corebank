package co.com.corebank360.usecase.account;

import co.com.corebank360.model.account.AccountNumber;
import co.com.corebank360.model.account.Recipient;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import reactor.core.publisher.Mono;

/** Encuentra la cuenta que alguien dictó por su número, antes de enviarle dinero. */
public class FindRecipientUseCase {
    private final AccountRepository accounts;

    public FindRecipientUseCase(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public Mono<Recipient> find(String number) {
        return Mono.fromCallable(() -> new AccountNumber(number))
                .onErrorMap(IllegalArgumentException.class,
                        error -> new BusinessException(ErrorCode.INVALID_QUERY, error.getMessage()))
                .flatMap(accounts::findRecipient)
                .switchIfEmpty(Mono.error(() -> new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND,
                        "La cuenta no existe")));
    }
}
