package co.com.corebank360.model.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Otros sistemas dependen del nombre de cada evento y de a qué se refiere. */
class DomainEventTest {
    private static final TransferId TRANSFER = TransferId.next();

    @Test
    void bothEventsAreAboutTheTransfer() {
        var completed = TransferCompleted.of(TRANSFER, AccountId.next(), AccountId.next(), Money.cop("50"), Instant.EPOCH);
        var reversed = TransferReversed.of(TRANSFER, UuidV7.next(), Money.cop("50"), Instant.EPOCH);

        assertEquals("transfer.completed", completed.type());
        assertEquals("transfer.reversed", reversed.type());
        assertEquals(TRANSFER.value(), completed.aggregateId());
        assertEquals(TRANSFER.value(), reversed.aggregateId());
        assertNotEquals(completed.eventId(), reversed.eventId());
    }
}
