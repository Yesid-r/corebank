package co.com.corebank360.usecase.customer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class RegisterCustomerUseCaseTest {
    private static final DocumentNumber DOCUMENT = new DocumentNumber("CC", "1000001");

    private final CustomerRepository customers = mock();
    private final RegisterCustomerUseCase useCase = new RegisterCustomerUseCase(customers);

    @Test
    void savesAndReturnsTheCustomer() {
        when(customers.save(any())).thenReturn(Mono.empty());

        var customer = useCase.register("ana", DOCUMENT, "Ana Prueba", "ana@example.com").block();

        assertEquals(DOCUMENT, customer.document());
        verify(customers).save(customer);
    }

    @Test
    void reportsThatTheCustomerAlreadyExists() {
        var duplicate = new BusinessException(ErrorCode.CUSTOMER_ALREADY_EXISTS, "Ya existe");
        when(customers.save(any())).thenReturn(Mono.error(duplicate));

        var registration = useCase.register("ana", DOCUMENT, "Ana Prueba", "ana@example.com");

        assertSame(duplicate, assertThrows(BusinessException.class, registration::block));
    }

    @Test
    void invalidDataIsNeverSaved() {
        var registration = useCase.register("ana", DOCUMENT, "", "ana@example.com");

        assertEquals(ErrorCode.INVALID_CUSTOMER, assertThrows(BusinessException.class, registration::block).code());
        verifyNoInteractions(customers);
    }
}
