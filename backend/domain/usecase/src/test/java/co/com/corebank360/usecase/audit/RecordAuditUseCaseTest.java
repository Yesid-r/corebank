package co.com.corebank360.usecase.audit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.audit.AuditRecord;
import co.com.corebank360.model.audit.gateways.AuditRepository;
import co.com.corebank360.model.event.gateways.ProcessedEventRepository;
import co.com.corebank360.model.shared.UuidV7;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.time.Instant;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.test.publisher.PublisherProbe;

class RecordAuditUseCaseTest {
    private static final AuditRecord ENTRY =
            new AuditRecord(UuidV7.next(), "transfer.completed", UuidV7.next(), "{}", Instant.EPOCH);

    private final ProcessedEventRepository processedEvents = mock();
    private final AuditRepository audit = mock();
    private final UnitOfWork unitOfWork = new UnitOfWork() {
        @Override
        public <T> Mono<T> execute(Supplier<Mono<T>> work) {
            return work.get();
        }
    };
    private final RecordAuditUseCase useCase = new RecordAuditUseCase(unitOfWork, processedEvents, audit);

    @Test
    void recordsANewEvent() {
        PublisherProbe<Void> saved = PublisherProbe.empty();
        when(processedEvents.register("audit", ENTRY.eventId())).thenReturn(Mono.just(true));
        when(audit.save(any())).thenReturn(saved.mono());

        StepVerifier.create(useCase.record(ENTRY)).verifyComplete();

        verify(audit).save(ENTRY);
        saved.assertWasSubscribed();
    }

    @Test
    void ignoresARepeatedEvent() {
        when(processedEvents.register("audit", ENTRY.eventId())).thenReturn(Mono.just(false));

        StepVerifier.create(useCase.record(ENTRY)).verifyComplete();

        verifyNoInteractions(audit);
    }
}
