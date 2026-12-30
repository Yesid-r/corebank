package co.com.corebank360.usecase.transfer;

import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.TransferId;
import java.time.Instant;
import java.util.Optional;

/** {@code effectiveAt} es desde cuándo aplica. Sin ella, desde que se registra. */
public record ReversalCommand(TransferId transfer, String reason, String requestedBy, Optional<Instant> effectiveAt) {
    private static final int MAX_REASON = 500;

    public ReversalCommand {
        if (reason == null || reason.isBlank() || reason.length() > MAX_REASON) {
            throw new BusinessException(ErrorCode.INVALID_REVERSAL, "El motivo es obligatorio, máximo 500 caracteres");
        }
    }
}
