package co.com.corebank360.usecase.customer;

import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import reactor.core.publisher.Mono;

/** No consulta antes si el cliente existe: entre consultar y guardar, otra solicitud podría registrarlo. */
public class RegisterCustomerUseCase {
    private final CustomerRepository customers;

    public RegisterCustomerUseCase(CustomerRepository customers) {
        this.customers = customers;
    }

    public Mono<Customer> register(String identitySubject, DocumentNumber document, String fullName, String email) {
        return Mono.fromSupplier(() -> Customer.register(identitySubject, document, fullName, email))
                .flatMap(customer -> customers.save(customer).thenReturn(customer));
    }
}
