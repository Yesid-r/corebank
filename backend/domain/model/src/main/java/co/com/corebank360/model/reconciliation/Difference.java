package co.com.corebank360.model.reconciliation;

import java.util.UUID;

/** Una diferencia abierta. Conserva su identificador mientras siga sin revisar, aunque aparezca cada día. */
public record Difference(UUID id, Mismatch mismatch) {
}
