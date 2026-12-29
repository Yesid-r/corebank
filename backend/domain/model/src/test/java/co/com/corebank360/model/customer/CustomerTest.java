package co.com.corebank360.model.customer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.com.corebank360.model.shared.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CustomerTest {
    private static final DocumentNumber DOCUMENT = new DocumentNumber("CC", "1000001");

    @Test
    void theSameDocumentWrittenDifferentlyIsEqual() {
        assertEquals(DOCUMENT, new DocumentNumber("cc", " 1.000.001 "));
    }

    @ParameterizedTest
    @CsvSource({"XX,1000001", "CC,12", "CC,10000'01", ",1000001", "CC,"})
    void rejectsAnInvalidDocument(String type, String number) {
        assertThrows(BusinessException.class, () -> new DocumentNumber(type, number));
    }

    @ParameterizedTest
    @CsvSource({",Ana,ana@example.com", "ana,,ana@example.com", "ana,Ana,", "ana,Ana,sin-arroba"})
    void rejectsIncompleteData(String subject, String name, String email) {
        assertThrows(BusinessException.class, () -> Customer.register(subject, DOCUMENT, name, email));
    }

    @Test
    void aNewCustomerIsActiveAndItsTextHidesPersonalData() {
        var customer = Customer.register("ana", DOCUMENT, " Ana Prueba ", "ana@example.com");
        assertTrue(customer.isActive());
        assertEquals("Ana Prueba", customer.fullName());
        assertFalse((customer + " " + customer.document()).matches(".*(Ana|1000001|example).*"));
    }
}
