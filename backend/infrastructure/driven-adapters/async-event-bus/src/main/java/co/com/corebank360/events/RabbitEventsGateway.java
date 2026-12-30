package co.com.corebank360.events;

import co.com.corebank360.model.event.PendingEvent;
import co.com.corebank360.model.event.gateways.EventsGateway;
import java.util.LinkedHashMap;
import java.util.Map;
import org.reactivecommons.api.domain.DomainEvent;
import org.reactivecommons.api.domain.DomainEventBus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publica con confirmación del broker. {@code mandatory} (application.yaml) hace que también falle si ninguna cola
 * recibe el evento: sin eso, RabbitMQ lo descarta y aun así responde que todo salió bien.
 */
@Component
public class RabbitEventsGateway implements EventsGateway {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Object>> FIELDS = new TypeReference<>() { };

    private final DomainEventBus bus;

    public RabbitEventsGateway(DomainEventBus bus) {
        this.bus = bus;
    }

    // El identificador es el guardado en Outbox. Uno nuevo en cada intento impediría reconocer los repetidos.
    @Override
    public Mono<Void> publish(PendingEvent event) {
        return Mono.defer(() -> {
            Map<String, Object> data = JSON.readValue(event.payload(), FIELDS);
            data.put("occurredAt", event.occurredAt().toString());
            return Mono.from(bus.emit(new DomainEvent<>(event.type(), event.eventId().toString(), data)));
        });
    }
}
