package co.com.corebank360.r2dbc;

import co.com.corebank360.model.event.DomainEvent;
import co.com.corebank360.model.event.PendingEvent;
import co.com.corebank360.model.event.TransferCompleted;
import co.com.corebank360.model.event.TransferReversed;
import co.com.corebank360.model.event.gateways.OutboxRepository;
import io.r2dbc.postgresql.codec.Json;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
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

    // SKIP LOCKED: dos copias de la API se reparten los eventos en vez de esperar o publicar lo mismo.
    @Override
    public Flux<PendingEvent> takePending(int limit) {
        return database.sql("""
                        SELECT event_id, type, payload, occurred_at
                        FROM outbox_event
                        WHERE published_at IS NULL
                        ORDER BY event_id
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """)
                .bind("limit", limit)
                .map(row -> new PendingEvent(row.get("event_id", UUID.class), row.get("type", String.class),
                        row.get("payload", Json.class).asString(), row.get("occurred_at", Instant.class)))
                .all();
    }

    @Override
    public Mono<Void> markPublished(List<UUID> eventIds) {
        return database.sql("UPDATE outbox_event SET published_at = clock_timestamp() WHERE event_id = ANY(:ids)")
                .bind("ids", eventIds.toArray(UUID[]::new))
                .fetch().rowsUpdated()
                .flatMap(rows -> Rows.requireExactly(eventIds.size(), rows, "marcar los eventos publicados"));
    }

    @Override
    public Mono<Boolean> markPending(UUID eventId) {
        return database.sql("UPDATE outbox_event SET published_at = NULL WHERE event_id = :id")
                .bind("id", eventId)
                .fetch().rowsUpdated()
                .map(rows -> rows == 1);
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
        if (event instanceof TransferReversed reversed) {
            return Map.of(
                    "transferId", reversed.transferId().value().toString(),
                    "reversalId", reversed.reversalId().toString(),
                    "amount", reversed.amount().amount().toPlainString(),
                    "currency", reversed.amount().currency().getCurrencyCode());
        }
        throw new IllegalArgumentException("Evento sin contrato definido: " + event.type());
    }
}
