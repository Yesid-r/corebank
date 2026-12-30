package co.com.corebank360.model.reconciliation.gateways;

import co.com.corebank360.model.reconciliation.Comparison;
import co.com.corebank360.model.reconciliation.Difference;
import co.com.corebank360.model.reconciliation.Mismatch;
import java.time.Instant;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ReconciliationRepository {
    /** Compara saldos y ledger en una sola consulta: con dos, una transferencia intermedia parecería una diferencia. */
    Mono<Comparison> compare();

    Mono<Void> saveRun(UUID run, Instant checkedAt, Comparison comparison);

    /** Abre la diferencia, o actualiza la que esa cuenta ya tenía abierta. */
    Mono<Difference> open(UUID run, Mismatch mismatch);

    Flux<Difference> findOpen();

    /** Devuelve {@code false} si no existe o ya se había revisado. */
    Mono<Boolean> review(UUID difference, String note, String reviewedBy, Instant reviewedAt);
}
