package co.com.corebank360.r2dbc;

import co.com.corebank360.model.audit.AuditRecord;
import co.com.corebank360.model.audit.gateways.AuditRepository;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
class R2dbcAuditRepository implements AuditRepository {
    private final DatabaseClient database;

    R2dbcAuditRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<Void> save(AuditRecord entry) {
        return database.sql("""
                        INSERT INTO audit_record (event_id, type, subject_id, detail, occurred_at)
                        VALUES (:eventId, :type, :subjectId, :detail, :occurredAt)
                        """)
                .bind("eventId", entry.eventId())
                .bind("type", entry.type())
                .bind("subjectId", entry.subjectId())
                .bind("detail", Json.of(entry.detail()))
                .bind("occurredAt", entry.occurredAt())
                .fetch().rowsUpdated()
                .flatMap(rows -> Rows.requireExactly(1, rows, "guardar la auditoría"));
    }
}
