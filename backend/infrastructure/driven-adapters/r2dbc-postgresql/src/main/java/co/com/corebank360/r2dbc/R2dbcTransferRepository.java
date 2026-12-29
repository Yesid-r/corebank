package co.com.corebank360.r2dbc;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.transfer.RejectionReason;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.model.transfer.TransferOrder;
import co.com.corebank360.model.transfer.TransferStatus;
import co.com.corebank360.model.transfer.gateways.TransferRepository;
import io.r2dbc.spi.Parameters;
import io.r2dbc.spi.R2dbcType;
import io.r2dbc.spi.Readable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
public class R2dbcTransferRepository implements TransferRepository {
    private final DatabaseClient database;

    public R2dbcTransferRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<Void> save(Transfer transfer) {
        TransferOrder order = transfer.order();
        String reason = transfer.rejectionReason() == null ? null : transfer.rejectionReason().name();
        return database.sql("""
                        INSERT INTO transfer (transfer_id, source_account_id, destination_account_id, amount, currency,
                                              status, rejection_reason, created_at)
                        VALUES (:id, :source, :destination, :amount, :currency, :status, :reason, :createdAt)
                        """)
                .bind("id", transfer.id().value())
                .bind("source", order.source().value())
                .bind("destination", order.destination().value())
                .bind("amount", order.amount().amount())
                .bind("currency", order.amount().currency().getCurrencyCode())
                .bind("status", transfer.status().name())
                .bind("reason", Parameters.in(R2dbcType.VARCHAR, reason))
                .bind("createdAt", transfer.createdAt())
                .then();
    }

    @Override
    public Mono<Transfer> findById(TransferId id) {
        return database.sql("""
                        SELECT transfer_id, source_account_id, destination_account_id, amount, currency, status,
                               rejection_reason, created_at
                        FROM transfer
                        WHERE transfer_id = :id
                        """)
                .bind("id", id.value())
                .map(R2dbcTransferRepository::toTransfer)
                .one();
    }

    private static Transfer toTransfer(Readable row) {
        String reason = row.get("rejection_reason", String.class);
        var amount = new Money(row.get("amount", BigDecimal.class),
                Currency.getInstance(row.get("currency", String.class)));
        var order = new TransferOrder(new AccountId(row.get("source_account_id", UUID.class)),
                new AccountId(row.get("destination_account_id", UUID.class)), amount);
        return new Transfer(new TransferId(row.get("transfer_id", UUID.class)), order,
                TransferStatus.valueOf(row.get("status", String.class)),
                reason == null ? null : RejectionReason.valueOf(reason),
                row.get("created_at", Instant.class));
    }
}
