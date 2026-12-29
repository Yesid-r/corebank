package co.com.corebank360.r2dbc;

import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.CustomerStatus;
import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import io.r2dbc.spi.Readable;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
public class R2dbcCustomerRepository implements CustomerRepository {
    private final DatabaseClient database;

    public R2dbcCustomerRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<Customer> findByIdentitySubject(String identitySubject) {
        return database.sql("""
                        SELECT customer_id, identity_subject, document_type, document_number, full_name, email, status
                        FROM customer
                        WHERE identity_subject = :subject
                        """)
                .bind("subject", identitySubject)
                .map(R2dbcCustomerRepository::toCustomer)
                .one();
    }

    @Override
    public Mono<Customer> findById(CustomerId id) {
        return database.sql("""
                        SELECT customer_id, identity_subject, document_type, document_number, full_name, email, status
                        FROM customer
                        WHERE customer_id = :id
                        """)
                .bind("id", id.value())
                .map(R2dbcCustomerRepository::toCustomer)
                .one();
    }

    @Override
    public Mono<Void> save(Customer customer) {
        return database.sql("""
                        INSERT INTO customer (customer_id, identity_subject, document_type, document_number,
                                              full_name, email, status)
                        VALUES (:id, :subject, :documentType, :documentNumber, :fullName, :email, :status)
                        """)
                .bind("id", customer.id().value())
                .bind("subject", customer.identitySubject())
                .bind("documentType", customer.document().type())
                .bind("documentNumber", customer.document().value())
                .bind("fullName", customer.fullName())
                .bind("email", customer.email())
                .bind("status", customer.status().name())
                .then()
                // Sin la causa: el mensaje de PostgreSQL incluye el documento, y terminaría en los logs.
                .onErrorMap(PostgresErrors::isDuplicate, error -> new BusinessException(
                        ErrorCode.CUSTOMER_ALREADY_EXISTS, "El cliente ya está registrado"));
    }

    private static Customer toCustomer(Readable row) {
        return new Customer(new CustomerId(row.get("customer_id", UUID.class)),
                row.get("identity_subject", String.class),
                new DocumentNumber(row.get("document_type", String.class), row.get("document_number", String.class)),
                row.get("full_name", String.class),
                row.get("email", String.class),
                CustomerStatus.valueOf(row.get("status", String.class)));
    }
}
