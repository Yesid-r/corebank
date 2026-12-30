package co.com.corebank360.model.customer.gateways;

import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.shared.CustomerId;
import reactor.core.publisher.Mono;

public interface CustomerRepository {
    Mono<Customer> findByIdentitySubject(String identitySubject);

    Mono<Customer> findById(CustomerId id);

    /** Falla con {@code CUSTOMER_ALREADY_EXISTS} si el documento o la identidad ya están registrados. */
    Mono<Void> save(Customer customer);
}
