package co.com.corebank360.r2dbc;

import static co.com.corebank360.r2dbc.TestBank.balanceOf;
import static co.com.corebank360.r2dbc.TestBank.openAccount;
import static co.com.corebank360.r2dbc.TestBank.owner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.com.corebank360.model.reconciliation.Difference;
import co.com.corebank360.model.reconciliation.Mismatch;
import co.com.corebank360.model.reconciliation.ReconciliationReport;
import co.com.corebank360.r2dbc.TestBank.Holder;
import co.com.corebank360.usecase.reconciliation.ReconcileUseCase;
import co.com.corebank360.usecase.reconciliation.ReviewDifferencesUseCase;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import reactor.core.publisher.Flux;

@Timeout(60)
class ReconciliationIntegrationTest {
    private static final TestBank BANK = new TestBank(Duration.ofSeconds(15));

    private final R2dbcReconciliationRepository repository = new R2dbcReconciliationRepository(BANK.database);
    private final ReconcileUseCase reconcile = new ReconcileUseCase(
            new ReactiveUnitOfWork(BANK.transaction, new SimpleMeterRegistry()), repository, Clock.systemUTC());
    private final ReviewDifferencesUseCase review = new ReviewDifferencesUseCase(repository, Clock.systemUTC());

    @AfterAll
    static void close() {
        BANK.pool.dispose();
    }

    @Test
    void reportsASeededDifferenceWithoutFixingIt() {
        Holder ana = openAccount("100.00");
        Holder withoutEntries = openAccount("0");
        change(ana, "+ 1");
        change(withoutEntries, "+ 5");

        Difference first = differenceOf(ana).orElseThrow();
        Difference nextDay = differenceOf(ana).orElseThrow();

        assertEquals(new Mismatch(ana.account(), new BigDecimal("101.00"), new BigDecimal("100.00")), first.mismatch());
        assertEquals(new BigDecimal("0.00"), differenceOf(withoutEntries).orElseThrow().mismatch().ledger());
        assertEquals(first, nextDay);
        assertEquals(new BigDecimal("101.00"), balanceOf(ana));

        review.review(first.id(), "Se investiga el ajuste manual", "operador").block();
        assertFalse(review.listOpen().collectList().block().contains(first));
        assertNotEquals(first.id(), differenceOf(ana).orElseThrow().id());

        change(ana, "- 1");
        change(withoutEntries, "- 5");
        assertTrue(differenceOf(ana).isEmpty());
    }

    @Test
    void transfersInProgressDoNotLookLikeDifferences() {
        Holder ana = openAccount("1000.00");
        Holder luis = openAccount("1000.00");
        var transfers = BANK.executeTransfer();
        Flux<?> traffic = Flux.merge(
                Flux.range(1000, 100).concatMap(i -> transfers.execute(ana.sends("1", luis, "ida-" + i))),
                Flux.range(1000, 100).concatMap(i -> transfers.execute(luis.sends("1", ana, "vuelta-" + i))));

        List<ReconciliationReport> reports = Flux.defer(reconcile::reconcile).repeat()
                .takeUntilOther(traffic.then()).collectList().block();

        assertTrue(reports.size() > 3, "Solo hubo " + reports.size() + " conciliaciones durante las transferencias");
        for (var report : reports) {
            assertTrue(report.ledgerBalanced());
            assertTrue(of(report, ana).isEmpty() && of(report, luis).isEmpty(), report::toString);
        }
    }

    private Optional<Difference> differenceOf(Holder holder) {
        return of(reconcile.reconcile().block(), holder);
    }

    private static Optional<Difference> of(ReconciliationReport report, Holder holder) {
        return report.differences().stream().filter(d -> d.mismatch().account().equals(holder.account())).findFirst();
    }

    private static void change(Holder holder, String adjustment) {
        owner.update("UPDATE account_balance SET balance = balance " + adjustment + " WHERE account_id = ?",
                holder.account().value());
    }
}
