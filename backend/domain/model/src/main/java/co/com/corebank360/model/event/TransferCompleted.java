package co.com.corebank360.model.event;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import java.time.Instant;
import java.util.UUID;

public record TransferCompleted(UUID eventId, TransferId transferId, AccountId source, AccountId destination,
                                Money amount, Instant occurredAt) implements DomainEvent {
    public static TransferCompleted of(TransferId transfer, AccountId source, AccountId destination,
                                       Money amount, Instant occurredAt) {
        return new TransferCompleted(UuidV7.next(), transfer, source, destination, amount, occurredAt);
    }

    @Override
    public String type() {
        return "transfer.completed";
    }

    @Override
    public UUID aggregateId() {
        return transferId.value();
    }
}
