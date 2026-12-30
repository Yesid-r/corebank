package co.com.corebank360.model.ledger;

import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Una línea del ledger como la ve el titular. {@code id} es el del asiento; el de la línea no sale de la base. */
public record Movement(UUID id, JournalEntryType type, EntrySide side, Money amount, Optional<TransferId> transferId,
                       Instant effectiveAt, Instant recordedAt) {
    /** Para un depósito, un crédito aumenta lo que el banco le debe al cliente: es dinero que entra. */
    public boolean isIncoming() {
        return side == EntrySide.CREDIT;
    }
}
