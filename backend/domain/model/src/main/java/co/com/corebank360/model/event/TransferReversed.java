package co.com.corebank360.model.event;

import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import java.time.Instant;
import java.util.UUID;

public record TransferReversed(UUID eventId, TransferId transferId, UUID reversalId, Money amount, Instant occurredAt)
        implements DomainEvent {
    public static TransferReversed of(TransferId transfer, UUID reversal, Money amount, Instant occurredAt) {
        return new TransferReversed(UuidV7.next(), transfer, reversal, amount, occurredAt);
    }

    @Override
    public String type() {
        return "transfer.reversed";
    }

    @Override
    public UUID aggregateId() {
        return transferId.value();
    }
}
