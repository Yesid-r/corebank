package co.com.corebank360.model.transfer;

import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import java.time.Instant;
import java.util.UUID;

/** Un intento de deshacer una transferencia: quién lo pidió, por qué y cómo terminó. */
public record Reversal(UUID id, TransferId transfer, ReversalStatus status, String reason, String requestedBy,
                       Instant createdAt) {
    public static Reversal completed(TransferId transfer, String reason, String requestedBy, Instant now) {
        return new Reversal(UuidV7.next(), transfer, ReversalStatus.COMPLETED, reason, requestedBy, now);
    }

    public static Reversal needingReview(TransferId transfer, String reason, String requestedBy, Instant now) {
        return new Reversal(UuidV7.next(), transfer, ReversalStatus.REVIEW_REQUIRED, reason, requestedBy, now);
    }

    public boolean isCompleted() {
        return status == ReversalStatus.COMPLETED;
    }
}
