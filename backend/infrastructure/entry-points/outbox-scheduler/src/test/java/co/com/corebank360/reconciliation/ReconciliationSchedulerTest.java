package co.com.corebank360.reconciliation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.reconciliation.Difference;
import co.com.corebank360.model.reconciliation.Mismatch;
import co.com.corebank360.model.reconciliation.ReconciliationReport;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.usecase.reconciliation.ReconcileUseCase;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class ReconciliationSchedulerTest {
    private final ReconcileUseCase reconcile = mock();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final ReconciliationScheduler scheduler = new ReconciliationScheduler(reconcile, metrics);

    @Test
    void theMetricFollowsTheLastReportAndAFailureDoesNotStopTheSchedule() {
        var difference = new Difference(UUID.randomUUID(),
                new Mismatch(AccountId.next(), BigDecimal.ONE, BigDecimal.ZERO));
        when(reconcile.reconcile()).thenReturn(Mono.just(report(List.of(difference))),
                Mono.error(new IllegalStateException("sin base de datos")), Mono.just(report(List.of())));

        for (double expected : new double[] {1, 1, 0}) {
            scheduler.reconcileDaily().block();
            assertEquals(expected, metrics.get("corebank.reconciliation.differences").gauge().value());
        }
    }

    private static ReconciliationReport report(List<Difference> differences) {
        return new ReconciliationReport(UUID.randomUUID(), Instant.EPOCH, 7, true, differences);
    }
}
