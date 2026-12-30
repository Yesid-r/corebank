package co.com.corebank360.model.event.gateways;

import co.com.corebank360.model.event.DomainEvent;
import co.com.corebank360.model.event.PendingEvent;
import java.util.List;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Guarda el evento en la transacción del negocio. Publicarlo es trabajo de otro proceso. */
public interface OutboxRepository {
    Mono<Void> save(DomainEvent event);

    /** Reserva los más antiguos hasta que termine la transacción. Omite los que ya reservó otro publicador. */
    Flux<PendingEvent> takePending(int limit);

    Mono<Void> markPublished(List<UUID> eventIds);

    /** Lo deja listo para salir otra vez con el mismo identificador. Devuelve {@code false} si no existe. */
    Mono<Boolean> markPending(UUID eventId);
}
