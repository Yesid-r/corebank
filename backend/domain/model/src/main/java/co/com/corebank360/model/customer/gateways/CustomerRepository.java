package co.com.corebank360.model.customer.gateways;

import co.com.corebank360.model.customer.Customer;
import reactor.core.publisher.Mono;

public interface CustomerRepository {
    Mono<Customer> findByIdentitySubject(String identitySubject);
}
