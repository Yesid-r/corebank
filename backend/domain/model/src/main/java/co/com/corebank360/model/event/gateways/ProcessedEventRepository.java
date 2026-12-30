package co.com.corebank360.model.event.gateways;

import java.util.UUID;
import reactor.core.publisher.Mono;

/** Recuerda qué eventos ya produjeron efecto. Se usa en la misma transacción que el efecto. */
public interface ProcessedEventRepository {
    /** Devuelve {@code false} si ese consumidor ya lo había procesado. */
    Mono<Boolean> register(String consumer, UUID eventId);
}
