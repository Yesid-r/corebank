package co.com.corebank360.model.idempotency;

import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.TransferId;

public record IdempotencyRecord(CustomerId customerId, IdempotencyKey key, Fingerprint fingerprint,
                                TransferId transferId) {
}
