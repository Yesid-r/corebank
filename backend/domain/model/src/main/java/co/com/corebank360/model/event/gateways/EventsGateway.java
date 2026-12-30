package co.com.corebank360.model.event.gateways;

import co.com.corebank360.model.event.PendingEvent;
import reactor.core.publisher.Mono;

public interface EventsGateway {
    /** Termina bien solo si el evento quedó guardado en una cola. Si hay duda, falla: repetirlo es seguro. */
    Mono<Void> publish(PendingEvent event);
}
