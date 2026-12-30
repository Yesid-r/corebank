package co.com.corebank360.usecase.reconciliation;

import co.com.corebank360.model.reconciliation.Comparison;
import co.com.corebank360.model.reconciliation.ReconciliationReport;
import co.com.corebank360.model.reconciliation.gateways.ReconciliationRepository;
import co.com.corebank360.model.shared.UuidV7;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Comprueba que cada saldo coincida con sus asientos, y que el ledger completo esté equilibrado. Informa y no corrige
 * (RN-10): ajustar el saldo solo borraría la evidencia del error que lo causó.
 */
public class ReconcileUseCase {
    private final UnitOfWork unitOfWork;
    private final ReconciliationRepository reconciliation;
    private final Clock clock;

    public ReconcileUseCase(UnitOfWork unitOfWork, ReconciliationRepository reconciliation, Clock clock) {
        this.unitOfWork = unitOfWork;
        this.reconciliation = reconciliation;
        this.clock = clock;
    }

    public Mono<ReconciliationReport> reconcile() {
        return unitOfWork.execute(() -> reconciliation.compare().flatMap(this::report));
    }

    private Mono<ReconciliationReport> report(Comparison comparison) {
        UUID run = UuidV7.next();
        Instant checkedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        boolean balanced = comparison.totalDebits().compareTo(comparison.totalCredits()) == 0;
        return reconciliation.saveRun(run, checkedAt, comparison)
                .thenMany(Flux.fromIterable(comparison.mismatches())
                        .concatMap(mismatch -> reconciliation.open(run, mismatch)))
                .collectList()
                .map(differences -> new ReconciliationReport(run, checkedAt, comparison.accountsChecked(), balanced,
                        differences));
    }
}
