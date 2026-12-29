package co.com.corebank360.usecase.account;

import co.com.corebank360.model.account.Balance;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.usecase.shared.AccountOwnership;
import reactor.core.publisher.Mono;

public class GetBalanceUseCase {
    private final AccountOwnership ownership;
    private final AccountRepository accounts;

    public GetBalanceUseCase(CustomerRepository customers, AccountRepository accounts) {
        this.ownership = new AccountOwnership(customers, accounts);
        this.accounts = accounts;
    }

    public Mono<Balance> get(String identitySubject, AccountId account) {
        return ownership.requireOwner(identitySubject, account,
                        () -> new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND, "La cuenta no existe"))
                .then(Mono.defer(() -> accounts.balanceOf(account)));
    }
}
