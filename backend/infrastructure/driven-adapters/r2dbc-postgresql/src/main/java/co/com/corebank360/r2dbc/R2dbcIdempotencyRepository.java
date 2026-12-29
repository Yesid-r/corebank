package co.com.corebank360.r2dbc;

import co.com.corebank360.model.idempotency.Fingerprint;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.idempotency.IdempotencyRecord;
import co.com.corebank360.model.idempotency.gateways.IdempotencyRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.TransferId;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

/** La clave se confirma o se revierte con el dinero. Por eso no hace falta un estado "en proceso" (ADR-004). */
@Repository
public class R2dbcIdempotencyRepository implements IdempotencyRepository {
    private final DatabaseClient database;

    public R2dbcIdempotencyRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<Boolean> reserve(CustomerId customer, IdempotencyKey key, Fingerprint fingerprint) {
        return database.sql("""
                        INSERT INTO idempotency_record (customer_id, idem_key, fingerprint)
                        VALUES (:customer, :key, :fingerprint)
                        ON CONFLICT DO NOTHING
                        """)
                .bind("customer", customer.value())
                .bind("key", key.value())
                .bind("fingerprint", fingerprint.value())
                .fetch().rowsUpdated()
                .map(rows -> rows == 1)
                .onErrorMap(PostgresErrors::isLockTimeout, error -> new BusinessException(
                        ErrorCode.OPERATION_IN_PROGRESS, "La solicitud original sigue en curso", error));
    }

    @Override
    public Mono<Void> complete(CustomerId customer, IdempotencyKey key, TransferId transfer) {
        return complete(customer, key, transfer.value(), """
                UPDATE idempotency_record SET transfer_id = :result
                WHERE customer_id = :customer AND idem_key = :key
                """);
    }

    @Override
    public Mono<Void> complete(CustomerId customer, IdempotencyKey key, AccountId openedAccount) {
        return complete(customer, key, openedAccount.value(), """
                UPDATE idempotency_record SET account_id = :result
                WHERE customer_id = :customer AND idem_key = :key
                """);
    }

    private Mono<Void> complete(CustomerId customer, IdempotencyKey key, UUID result, String sql) {
        return database.sql(sql)
                .bind("result", result)
                .bind("customer", customer.value())
                .bind("key", key.value())
                .fetch().rowsUpdated()
                .flatMap(rows -> Rows.requireExactly(1, rows, "completar la clave de idempotencia"));
    }

    @Override
    public Mono<IdempotencyRecord> find(CustomerId customer, IdempotencyKey key) {
        return database.sql("""
                        SELECT fingerprint, coalesce(transfer_id, account_id) AS result_id
                        FROM idempotency_record
                        WHERE customer_id = :customer AND idem_key = :key
                        """)
                .bind("customer", customer.value())
                .bind("key", key.value())
                .map(row -> new IdempotencyRecord(customer, key,
                        new Fingerprint(row.get("fingerprint", String.class)),
                        row.get("result_id", UUID.class)))
                .one();
    }
}
