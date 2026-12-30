package co.com.corebank360.usecase.account;

import co.com.corebank360.model.account.AccountSummary;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Las cuentas de quien llama. Alguien con usuario pero sin registrar en el banco todavía no tiene ninguna. */
public class ListAccountsUseCase {
    private final CustomerRepository customers;
    private final AccountRepository accounts;

    public ListAccountsUseCase(CustomerRepository customers, AccountRepository accounts) {
        this.customers = customers;
        this.accounts = accounts;
    }

    public Flux<AccountSummary> list(String identitySubject) {
        return customers.findByIdentitySubject(identitySubject)
                .flatMap(customer -> customer.isActive() ? Mono.just(customer)
                        : Mono.error(() -> new BusinessException(ErrorCode.CUSTOMER_NOT_OPERATIONAL,
                                "El cliente no está activo")))
                .flatMapMany(customer -> accounts.findByCustomer(customer.id()));
    }
}
