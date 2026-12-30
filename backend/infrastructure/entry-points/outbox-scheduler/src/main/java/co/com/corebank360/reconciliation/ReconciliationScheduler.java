package co.com.corebank360.reconciliation;

import co.com.corebank360.model.reconciliation.ReconciliationReport;
import co.com.corebank360.usecase.reconciliation.ReconcileUseCase;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Concilia cada día. Dos copias de la API lo harían dos veces, sin daño: la diferencia ya abierta se actualiza. */
@Component
@EnableScheduling
class ReconciliationScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(ReconciliationScheduler.class);

    private final ReconcileUseCase reconcile;
    private final AtomicInteger openDifferences;

    ReconciliationScheduler(ReconcileUseCase reconcile, MeterRegistry metrics) {
        this.reconcile = reconcile;
        this.openDifferences = metrics.gauge("corebank.reconciliation.differences", new AtomicInteger());
    }

    @Scheduled(cron = "${reconciliation.cron}", zone = "America/Bogota")
    Mono<Void> reconcileDaily() {
        return reconcile.reconcile()
                .doOnNext(this::announce)
                .doOnError(error -> LOG.error("No se pudo conciliar", error))
                .onErrorComplete()
                .then();
    }

    private void announce(ReconciliationReport report) {
        openDifferences.set(report.differences().size());
        if (report.isClean()) {
            LOG.info("Conciliación {}: {} cuentas sin diferencias", report.id(), report.accountsChecked());
        } else {
            LOG.error("Conciliación {}: {} diferencias en {} cuentas, ledger equilibrado: {}", report.id(),
                    report.differences().size(), report.accountsChecked(), report.ledgerBalanced());
        }
    }
}
