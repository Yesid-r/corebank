package co.com.corebank360.model.ledger;

import java.time.Instant;
import java.util.UUID;

/** Un asiento que ya está en el ledger y desde cuándo cuenta. */
public record RecordedEntry(UUID id, Instant effectiveAt) {
}
