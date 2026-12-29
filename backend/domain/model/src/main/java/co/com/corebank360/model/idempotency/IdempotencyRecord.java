package co.com.corebank360.model.idempotency;

import co.com.corebank360.model.shared.CustomerId;
import java.util.UUID;

/** {@code resultId} identifica lo que creó la solicitud original: una transferencia o una cuenta. */
public record IdempotencyRecord(CustomerId customerId, IdempotencyKey key, Fingerprint fingerprint,
                                UUID resultId) {
}
