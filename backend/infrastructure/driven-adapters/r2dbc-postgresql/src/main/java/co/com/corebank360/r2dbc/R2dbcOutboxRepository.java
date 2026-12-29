package co.com.corebank360.r2dbc;

import co.com.corebank360.model.event.DomainEvent;
import co.com.corebank360.model.event.TransferCompleted;
import co.com.corebank360.model.event.gateways.OutboxRepository;
import io.r2dbc.postgresql.codec.Json;
import java.util.Map;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class R2dbcOutboxRepository implements OutboxRepository {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final DatabaseClient database;

    public R2dbcOutboxRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<Void> save(DomainEvent event) {
        return database.sql("""
                        INSERT INTO outbox_event (event_id, type, aggregate_id, payload, occurred_at)
                        VALUES (:id, :type, :aggregate, :payload, :occurredAt)
                        """)
                .bind("id", event.eventId())
                .bind("type", event.type())
                .bind("aggregate", event.aggregateId())
                .bind("payload", Json.of(JSON.writeValueAsString(payloadOf(event))))
                .bind("occurredAt", event.occurredAt())
                .then();
    }

    // El contrato del evento se escribe a mano para que renombrar un campo Java no lo cambie sin querer.
    private static Map<String, String> payloadOf(DomainEvent event) {
        if (event instanceof TransferCompleted completed) {
            return Map.of(
                    "transferId", completed.transferId().value().toString(),
                    "sourceAccountId", completed.source().value().toString(),
                    "destinationAccountId", completed.destination().value().toString(),
                    "amount", completed.amount().amount().toPlainString(),
                    "currency", completed.amount().currency().getCurrencyCode());
        }
        throw new IllegalArgumentException("Evento sin contrato definido: " + event.type());
    }
}
