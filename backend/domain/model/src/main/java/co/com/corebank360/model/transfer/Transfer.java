package co.com.corebank360.model.transfer;

import co.com.corebank360.model.shared.TransferId;
import java.time.Instant;
import java.util.Objects;

/** Resultado definitivo. No existe un estado pendiente porque todo ocurre en una sola transacción. */
public record Transfer(TransferId id, TransferOrder order, TransferStatus status,
                       RejectionReason rejectionReason, Instant createdAt) {
    public Transfer {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        if ((status == TransferStatus.REJECTED) != (rejectionReason != null)) {
            throw new IllegalArgumentException("Solo una transferencia rechazada lleva motivo, y siempre lo lleva");
        }
    }

    public static Transfer completed(TransferOrder order, Instant now) {
        return new Transfer(TransferId.next(), order, TransferStatus.COMPLETED, null, now);
    }

    public static Transfer rejected(TransferOrder order, RejectionReason reason, Instant now) {
        return new Transfer(TransferId.next(), order, TransferStatus.REJECTED, reason, now);
    }

    public boolean isCompleted() {
        return status == TransferStatus.COMPLETED;
    }
}
