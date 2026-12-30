package co.com.corebank360.usecase.audit;

import co.com.corebank360.model.audit.AuditRecord;
import co.com.corebank360.model.audit.gateways.AuditRepository;
import co.com.corebank360.model.event.gateways.ProcessedEventRepository;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import reactor.core.publisher.Mono;

/**
 * Un evento puede llegar varias veces y debe dejar un solo registro. Anotar que se procesó y guardar la auditoría van
 * en la misma transacción: separados, una caída entre los dos perdería el registro o lo repetiría.
 */
public class RecordAuditUseCase {
    static final String CONSUMER = "audit";

    private final UnitOfWork unitOfWork;
    private final ProcessedEventRepository processedEvents;
    private final AuditRepository audit;

    public RecordAuditUseCase(UnitOfWork unitOfWork, ProcessedEventRepository processedEvents, AuditRepository audit) {
        this.unitOfWork = unitOfWork;
        this.processedEvents = processedEvents;
        this.audit = audit;
    }

    public Mono<Void> record(AuditRecord entry) {
        return unitOfWork.execute(() -> processedEvents.register(CONSUMER, entry.eventId())
                .flatMap(isNew -> isNew ? audit.save(entry) : Mono.empty()));
    }
}
