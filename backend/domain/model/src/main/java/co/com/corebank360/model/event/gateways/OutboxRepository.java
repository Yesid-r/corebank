package co.com.corebank360.model.event.gateways;

import co.com.corebank360.model.event.DomainEvent;
import reactor.core.publisher.Mono;

/** Guarda el evento en la transacción del negocio. Publicarlo es trabajo de otro proceso. */
public interface OutboxRepository {
    Mono<Void> save(DomainEvent event);
}
