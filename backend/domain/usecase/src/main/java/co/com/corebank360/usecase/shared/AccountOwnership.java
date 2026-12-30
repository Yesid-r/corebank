package co.com.corebank360.usecase.shared;

import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import java.util.function.Supplier;
import reactor.core.publisher.Mono;

/** Comprueba que una cuenta es de quien llama (RN-03). Todo caso de uso que reciba una cuenta del cliente la usa. */
public class AccountOwnership {
    private final CustomerRepository customers;
    private final AccountRepository accounts;

    public AccountOwnership(CustomerRepository customers, AccountRepository accounts) {
        this.customers = customers;
        this.accounts = accounts;
    }

    /** {@code notFound} se usa igual si la cuenta no existe o es de otro: no revela qué cuentas existen. */
    public Mono<Customer> requireOwner(String identitySubject, AccountId account, Supplier<BusinessException> notFound) {
        return customers.findByIdentitySubject(identitySubject)
                .switchIfEmpty(Mono.error(notFound))
                .flatMap(customer -> customer.isActive() ? Mono.just(customer)
                        : Mono.error(() -> new BusinessException(ErrorCode.CUSTOMER_NOT_OPERATIONAL,
                                "El cliente no está activo")))
                .flatMap(customer -> accounts.findById(account)
                        .filter(found -> found.belongsTo(customer.id()))
                        .switchIfEmpty(Mono.error(notFound))
                        .thenReturn(customer));
    }
}
