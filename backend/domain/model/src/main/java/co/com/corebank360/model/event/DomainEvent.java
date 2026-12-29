package co.com.corebank360.model.event;

import java.time.Instant;
import java.util.UUID;

/** El identificador se crea una sola vez, aquí. Es lo que permite reconocer un evento repetido. */
public interface DomainEvent {
    UUID eventId();

    String type();

    UUID aggregateId();

    Instant occurredAt();
}
