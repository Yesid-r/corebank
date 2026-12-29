package co.com.corebank360.model.customer;

import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;

public record Customer(CustomerId id, String identitySubject, DocumentNumber document,
                       String fullName, String email, CustomerStatus status) {
    private static final int MAX_TEXT = 200;

    /** Un cliente nuevo queda activo. {@code identitySubject} es su usuario en el proveedor de identidad. */
    public static Customer register(String identitySubject, DocumentNumber document, String fullName, String email) {
        if (isMissing(identitySubject) || isMissing(fullName) || isMissing(email) || !email.contains("@")) {
            throw new BusinessException(ErrorCode.INVALID_CUSTOMER, "Falta la identidad, el nombre o un correo válido");
        }
        return new Customer(CustomerId.next(), identitySubject, document, fullName.strip(), email.strip(),
                CustomerStatus.ACTIVE);
    }

    public boolean isActive() {
        return status == CustomerStatus.ACTIVE;
    }

    private static boolean isMissing(String text) {
        return text == null || text.isBlank() || text.length() > MAX_TEXT;
    }

    /** Sin datos personales: este valor puede terminar en un log. */
    @Override
    public String toString() {
        return "Customer[" + id.value() + ", " + status + "]";
    }
}
