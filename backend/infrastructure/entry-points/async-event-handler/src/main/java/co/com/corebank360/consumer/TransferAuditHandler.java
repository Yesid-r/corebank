package co.com.corebank360.consumer;

import co.com.corebank360.model.audit.AuditRecord;
import co.com.corebank360.usecase.audit.RecordAuditUseCase;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.reactivecommons.api.domain.DomainEvent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** Traduce el mensaje. Si le falta un dato falla, y termina en la cola de mensajes fallidos en vez de perderse. */
@Component
public class TransferAuditHandler {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RecordAuditUseCase recordAudit;

    public TransferAuditHandler(RecordAuditUseCase recordAudit) {
        this.recordAudit = recordAudit;
    }

    public Mono<Void> handle(DomainEvent<?> event) {
        return Mono.defer(() -> {
            Map<?, ?> data = (Map<?, ?>) event.getData();
            return recordAudit.record(new AuditRecord(UUID.fromString(event.getEventId()), event.getName(),
                    UUID.fromString(required(data, "transferId")), JSON.writeValueAsString(data),
                    Instant.parse(required(data, "occurredAt"))));
        });
    }

    private static String required(Map<?, ?> data, String field) {
        if (data.get(field) instanceof String value) {
            return value;
        }
        throw new IllegalArgumentException("Al evento le falta " + field);
    }
}
