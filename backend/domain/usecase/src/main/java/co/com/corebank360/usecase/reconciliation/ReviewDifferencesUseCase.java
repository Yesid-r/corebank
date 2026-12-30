package co.com.corebank360.usecase.reconciliation;

import co.com.corebank360.model.reconciliation.Difference;
import co.com.corebank360.model.reconciliation.gateways.ReconciliationRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import java.time.Clock;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Una persona explica cada diferencia. Si la causa sigue ahí, la siguiente conciliación abre otra. */
public class ReviewDifferencesUseCase {
    private static final int MAX_NOTE = 500;

    private final ReconciliationRepository reconciliation;
    private final Clock clock;

    public ReviewDifferencesUseCase(ReconciliationRepository reconciliation, Clock clock) {
        this.reconciliation = reconciliation;
        this.clock = clock;
    }

    public Flux<Difference> listOpen() {
        return reconciliation.findOpen();
    }

    public Mono<Void> review(UUID difference, String note, String reviewedBy) {
        if (note == null || note.isBlank() || note.length() > MAX_NOTE) {
            return Mono.error(() -> new BusinessException(ErrorCode.INVALID_REVIEW,
                    "La explicación es obligatoria, máximo 500 caracteres"));
        }
        return reconciliation.review(difference, note, reviewedBy, clock.instant())
                .flatMap(reviewed -> reviewed ? Mono.empty()
                        : Mono.error(new BusinessException(ErrorCode.DIFFERENCE_NOT_FOUND,
                                "No hay una diferencia abierta con ese identificador")));
    }
}
