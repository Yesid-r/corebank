package co.com.corebank360.r2dbc;

import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.CustomerStatus;
import co.com.corebank360.model.customer.DocumentNumber;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.shared.CustomerId;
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

    private static Customer toCustomer(Readable row) {
        return new Customer(new CustomerId(row.get("customer_id", UUID.class)),
                row.get("identity_subject", String.class),
                new DocumentNumber(row.get("document_type", String.class), row.get("document_number", String.class)),
                row.get("full_name", String.class),
                row.get("email", String.class),
                CustomerStatus.valueOf(row.get("status", String.class)));
    }
}
