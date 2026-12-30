package co.com.corebank360.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.event.PendingEvent;
import co.com.corebank360.model.shared.UuidV7;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.reactivecommons.api.domain.DomainEvent;
import org.reactivecommons.api.domain.DomainEventBus;
import reactor.core.publisher.Mono;

class RabbitEventsGatewayTest {
    private static final PendingEvent EVENT = new PendingEvent(UuidV7.next(), "transfer.completed",
            "{\"amount\":\"80.00\"}", Instant.parse("2026-12-30T10:15:30Z"));

    private final DomainEventBus bus = mock();
    private final RabbitEventsGateway gateway = new RabbitEventsGateway(bus);

    @Test
    void keepsTheStoredIdentifier() {
        when(bus.emit(any(DomainEvent.class))).thenReturn(Mono.empty());

        gateway.publish(EVENT).block();

        verify(bus).emit(new DomainEvent<>("transfer.completed", EVENT.eventId().toString(),
                Map.of("amount", "80.00", "occurredAt", "2026-12-30T10:15:30Z")));
    }

    @Test
    void aFailureIsNotHidden() {
        when(bus.emit(any(DomainEvent.class))).thenReturn(Mono.error(new IllegalStateException("sin confirmación")));

        assertEquals("sin confirmación",
                assertThrows(IllegalStateException.class, gateway.publish(EVENT)::block).getMessage());
    }
}
