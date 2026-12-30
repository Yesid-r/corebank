package co.com.corebank360.r2dbc;

import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.transfer.Reversal;
import co.com.corebank360.model.transfer.ReversalStatus;
import co.com.corebank360.model.transfer.gateways.ReversalRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
class R2dbcReversalRepository implements ReversalRepository {
    private final DatabaseClient database;

    R2dbcReversalRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<Void> save(Reversal reversal) {
        return database.sql("""
                        INSERT INTO reversal (reversal_id, transfer_id, status, reason, requested_by, created_at)
                        VALUES (:id, :transfer, :status, :reason, :requestedBy, :createdAt)
                        """)
                .bind("id", reversal.id())
                .bind("transfer", reversal.transfer().value())
                .bind("status", reversal.status().name())
                .bind("reason", reversal.reason())
                .bind("requestedBy", reversal.requestedBy())
                .bind("createdAt", reversal.createdAt())
                .then();
    }

    @Override
    public Mono<Reversal> findCompleted(TransferId transfer) {
        return database.sql("""
                        SELECT reversal_id, reason, requested_by, created_at
                        FROM reversal
                        WHERE transfer_id = :transfer AND status = 'COMPLETED'
                        """)
                .bind("transfer", transfer.value())
                .map(row -> new Reversal(row.get("reversal_id", UUID.class), transfer, ReversalStatus.COMPLETED,
                        row.get("reason", String.class), row.get("requested_by", String.class),
                        row.get("created_at", Instant.class)))
                .one();
    }
}
