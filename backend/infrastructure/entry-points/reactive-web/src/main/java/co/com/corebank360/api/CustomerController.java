package co.com.corebank360.api;

import static co.com.corebank360.api.ApiInput.required;

import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.usecase.customer.RegisterCustomerUseCase;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class CustomerController {
    private final RegisterCustomerUseCase registerCustomer;

    CustomerController(RegisterCustomerUseCase registerCustomer) {
        this.registerCustomer = registerCustomer;
    }

    @PostMapping("/api/v1/customers")
    @ResponseStatus(HttpStatus.CREATED)
    Mono<CustomerResponse> register(@RequestBody CustomerRequest request) {
        var document = required(request.document(), "document");
        return registerCustomer.register(request.identitySubject(),
                        new DocumentNumber(document.type(), document.number()), request.fullName(), request.email())
                .map(CustomerResponse::from);
    }

    record CustomerRequest(String identitySubject, Document document, String fullName, String email) {
    }

    record Document(String type, String number) {
    }

    /** No devuelve los datos personales: quien registra ya los tiene. */
    record CustomerResponse(UUID id, String status) {
        static CustomerResponse from(Customer customer) {
            return new CustomerResponse(customer.id().value(), customer.status().name());
        }
    }
}
