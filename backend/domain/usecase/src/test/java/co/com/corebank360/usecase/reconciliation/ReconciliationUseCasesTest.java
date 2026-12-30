package co.com.corebank360.usecase.reconciliation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.reconciliation.Comparison;
import co.com.corebank360.model.reconciliation.Difference;
import co.com.corebank360.model.reconciliation.Mismatch;
import co.com.corebank360.model.reconciliation.ReconciliationReport;
import co.com.corebank360.model.reconciliation.gateways.ReconciliationRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.UuidV7;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.publisher.PublisherProbe;

class ReconciliationUseCasesTest {
    private static final Instant NOW = Instant.parse("2026-12-30T07:00:00.123456789Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Mismatch MISMATCH =
            new Mismatch(AccountId.next(), new BigDecimal("101.00"), new BigDecimal("100.00"));
    private static final Difference DIFFERENCE = new Difference(UuidV7.next(), MISMATCH);

    private final ReconciliationRepository repository = mock();
    private final UnitOfWork unitOfWork = new UnitOfWork() {
        @Override
        public <T> Mono<T> execute(Supplier<Mono<T>> work) {
            return work.get();
        }
    };
    private final ReconcileUseCase reconcile = new ReconcileUseCase(unitOfWork, repository, CLOCK);
    private final ReviewDifferencesUseCase review = new ReviewDifferencesUseCase(repository, CLOCK);

    @Test
    void savesTheRunAndEachDifference() {
        PublisherProbe<Void> saved = PublisherProbe.empty();
        when(repository.saveRun(any(), any(), any())).thenReturn(saved.mono());
        when(repository.open(any(), eq(MISMATCH))).thenReturn(Mono.just(DIFFERENCE));

        ReconciliationReport report = reconcileWith("10.0", "10.00", MISMATCH);

        saved.assertWasSubscribed();
        verify(repository).open(report.id(), MISMATCH);
        assertEquals(List.of(DIFFERENCE), report.differences());
        assertEquals(Instant.parse("2026-12-30T07:00:00.123456Z"), report.checkedAt());
        assertEquals(7, report.accountsChecked());
        assertTrue(report.ledgerBalanced());
        assertFalse(report.isClean());
    }

    @Test
    void itIsCleanOnlyIfTheLedgerIsAlsoBalanced() {
        when(repository.saveRun(any(), any(), any())).thenReturn(Mono.empty());

        assertTrue(reconcileWith("10.00", "10.00").isClean());
        assertFalse(reconcileWith("10.00", "9.99").isClean());
    }

    @Test
    void listsAndReviews() {
        when(repository.findOpen()).thenReturn(Flux.just(DIFFERENCE));
        when(repository.review(DIFFERENCE.id(), "x".repeat(500), "eva", NOW)).thenReturn(Mono.just(true));

        assertEquals(List.of(DIFFERENCE), review.listOpen().collectList().block());
        review.review(DIFFERENCE.id(), "x".repeat(500), "eva").block();

        verify(repository).review(DIFFERENCE.id(), "x".repeat(500), "eva", NOW);
    }

    @Test
    void aDifferenceThatIsNotOpenCannotBeReviewed() {
        when(repository.review(any(), any(), any(), any())).thenReturn(Mono.just(false));

        assertFails(ErrorCode.DIFFERENCE_NOT_FOUND, "Explicada");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {" ", "LARGO"})
    void theExplanationIsRequiredAndShort(String note) {
        assertFails(ErrorCode.INVALID_REVIEW, "LARGO".equals(note) ? "x".repeat(501) : note);
        verifyNoInteractions(repository);
    }

    private ReconciliationReport reconcileWith(String debits, String credits, Mismatch... mismatches) {
        when(repository.compare()).thenReturn(Mono.just(new Comparison(7, new BigDecimal(debits),
                new BigDecimal(credits), List.of(mismatches))));
        return reconcile.reconcile().block();
    }

    private void assertFails(ErrorCode code, String note) {
        UUID id = UuidV7.next();
        assertEquals(code, assertThrows(BusinessException.class, review.review(id, note, "eva")::block).code());
    }
}
