package co.com.corebank360.api;

import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.transfer.Reversal;
import co.com.corebank360.usecase.transfer.ReversalCommand;
import co.com.corebank360.usecase.transfer.ReverseTransferUseCase;
import java.security.Principal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class ReversalController {
    private final ReverseTransferUseCase reverseTransfer;

    ReversalController(ReverseTransferUseCase reverseTransfer) {
        this.reverseTransfer = reverseTransfer;
    }

    @PostMapping("/api/v1/transfers/{transferId}/reversals")
    @ResponseStatus(HttpStatus.CREATED)
    Mono<ReversalResponse> reverse(Principal caller, @PathVariable("transferId") UUID transferId,
                                   @RequestBody ReversalRequest request) {
        return reverseTransfer.reverse(new ReversalCommand(new TransferId(transferId), request.reason(),
                        caller.getName(), Optional.ofNullable(request.effectiveAt())))
                .map(ReversalController::completedOrFail);
    }

    // El intento ya quedó guardado para revisión. El error se crea fuera de la transacción, para no revertirlo.
    private static ReversalResponse completedOrFail(Reversal reversal) {
        if (!reversal.isCompleted()) {
            throw new BusinessException(ErrorCode.REVERSAL_NEEDS_REVIEW,
                    "El dinero ya no está disponible. El reverso quedó pendiente de revisión");
        }
        return new ReversalResponse(reversal.id(), reversal.transfer().value(), reversal.status().name(),
                reversal.createdAt());
    }

    record ReversalRequest(String reason, Instant effectiveAt) {
    }

    record ReversalResponse(UUID id, UUID transferId, String status, Instant createdAt) {
    }
}
