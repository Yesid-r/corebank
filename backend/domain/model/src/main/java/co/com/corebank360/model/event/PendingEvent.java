package co.com.corebank360.model.event;

import java.time.Instant;
import java.util.UUID;

/** Un evento guardado que falta publicar. {@code payload} es el JSON tal como quedó en Outbox. */
public record PendingEvent(UUID eventId, String type, String payload, Instant occurredAt) {
}
