package co.com.corebank360.model.audit.gateways;

import co.com.corebank360.model.audit.AuditRecord;
import reactor.core.publisher.Mono;

public interface AuditRepository {
    Mono<Void> save(AuditRecord entry);
}
