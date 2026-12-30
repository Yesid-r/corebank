package co.com.corebank360.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.audit.AuditRecord;
import co.com.corebank360.usecase.audit.RecordAuditUseCase;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.reactivecommons.api.domain.DomainEvent;
import reactor.core.publisher.Mono;

class TransferAuditHandlerTest {
    private static final String EVENT = "0197f000-0000-7000-8000-00000000000a";
    private static final String TRANSFER = "0197f000-0000-7000-8000-00000000000b";

    private final RecordAuditUseCase recordAudit = mock();
    private final TransferAuditHandler handler = new TransferAuditHandler(recordAudit);

    @Test
    void translatesTheMessage() {
        when(recordAudit.record(any())).thenReturn(Mono.empty());
        var data = new java.util.TreeMap<>(Map.of("transferId", TRANSFER, "occurredAt", "2026-12-30T10:15:30Z"));

        handler.handle(new DomainEvent<>("transfer.completed", EVENT, data)).block();

        verify(recordAudit).record(new AuditRecord(UUID.fromString(EVENT), "transfer.completed",
                UUID.fromString(TRANSFER), "{\"occurredAt\":\"2026-12-30T10:15:30Z\",\"transferId\":\"" + TRANSFER + "\"}",
                Instant.parse("2026-12-30T10:15:30Z")));
    }

    @Test
    void anIncompleteMessageFailsInsteadOfBeingIgnored() {
        var event = new DomainEvent<>("transfer.completed", EVENT, Map.of("occurredAt", "2026-12-30T10:15:30Z"));

        var error = assertThrows(IllegalArgumentException.class, handler.handle(event)::block);
        assertEquals("Al evento le falta transferId", error.getMessage());
        verifyNoInteractions(recordAudit);
    }
}
