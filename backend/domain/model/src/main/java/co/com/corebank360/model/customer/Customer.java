package co.com.corebank360.model.customer;

import co.com.corebank360.model.shared.CustomerId;

public record Customer(CustomerId id, String identitySubject, DocumentNumber document,
                       String fullName, String email, CustomerStatus status) {
    public boolean isActive() {
        return status == CustomerStatus.ACTIVE;
    }

    /** Sin datos personales: este valor puede terminar en un log. */
    @Override
    public String toString() {
        return "Customer[" + id.value() + ", " + status + "]";
    }
}
