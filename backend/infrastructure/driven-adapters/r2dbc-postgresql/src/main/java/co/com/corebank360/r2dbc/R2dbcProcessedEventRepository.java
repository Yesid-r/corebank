package co.com.corebank360.r2dbc;

import co.com.corebank360.model.event.gateways.ProcessedEventRepository;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
class R2dbcProcessedEventRepository implements ProcessedEventRepository {
    private final DatabaseClient database;

    R2dbcProcessedEventRepository(DatabaseClient database) {
        this.database = database;
    }

    // Si el mismo evento llega dos veces a la vez, el segundo INSERT espera a que el primero confirme o se revierta.
    // Consultar antes de insertar dejaría pasar a los dos.
    @Override
    public Mono<Boolean> register(String consumer, UUID eventId) {
        return database.sql("""
                        INSERT INTO processed_event (consumer, event_id) VALUES (:consumer, :eventId)
                        ON CONFLICT DO NOTHING
                        """)
                .bind("consumer", consumer)
                .bind("eventId", eventId)
                .fetch().rowsUpdated()
                .map(rows -> rows == 1);
    }
}
