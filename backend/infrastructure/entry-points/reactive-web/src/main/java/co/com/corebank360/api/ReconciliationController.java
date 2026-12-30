package co.com.corebank360.api;

import co.com.corebank360.model.reconciliation.Difference;
import co.com.corebank360.model.reconciliation.ReconciliationReport;
import co.com.corebank360.usecase.reconciliation.ReconcileUseCase;
import co.com.corebank360.usecase.reconciliation.ReviewDifferencesUseCase;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
class ReconciliationController {
    private final ReconcileUseCase reconcile;
    private final ReviewDifferencesUseCase reviewDifferences;

    ReconciliationController(ReconcileUseCase reconcile, ReviewDifferencesUseCase reviewDifferences) {
        this.reconcile = reconcile;
        this.reviewDifferences = reviewDifferences;
    }

    @PostMapping("/api/v1/reconciliations")
    @ResponseStatus(HttpStatus.CREATED)
    Mono<ReconciliationResponse> run() {
        return reconcile.reconcile().map(ReconciliationResponse::from);
    }

    @GetMapping("/api/v1/reconciliation-differences")
    Flux<DifferenceResponse> open() {
        return reviewDifferences.listOpen().map(DifferenceResponse::from);
    }

    @PostMapping("/api/v1/reconciliation-differences/{differenceId}/review")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    Mono<Void> review(Principal caller, @PathVariable("differenceId") UUID differenceId,
                      @RequestBody ReviewRequest request) {
        return reviewDifferences.review(differenceId, request.note(), caller.getName());
    }

    record ReviewRequest(String note) {
    }

    record ReconciliationResponse(UUID id, Instant checkedAt, long accountsChecked, boolean ledgerBalanced,
                                  List<DifferenceResponse> differences) {
        static ReconciliationResponse from(ReconciliationReport report) {
            return new ReconciliationResponse(report.id(), report.checkedAt(), report.accountsChecked(),
                    report.ledgerBalanced(), report.differences().stream().map(DifferenceResponse::from).toList());
        }
    }

    record DifferenceResponse(UUID id, UUID accountId, String operationalBalance, String ledgerBalance) {
        static DifferenceResponse from(Difference difference) {
            var mismatch = difference.mismatch();
            return new DifferenceResponse(difference.id(), mismatch.account().value(),
                    mismatch.operational().toPlainString(), mismatch.ledger().toPlainString());
        }
    }
}
