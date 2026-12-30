package co.com.corebank360.model.audit;

import java.time.Instant;
import java.util.UUID;

/** Constancia de algo que ocurrió. {@code subjectId} dice sobre qué; {@code detail} es JSON. */
public record AuditRecord(UUID eventId, String type, UUID subjectId, String detail, Instant occurredAt) {
}
