package co.com.corebank360.model.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JournalEntryTest {
    private static final AccountId ANA = AccountId.next();
    private static final AccountId LUIS = AccountId.next();

    @Test
    void transferDebitsTheSourceAndCreditsTheDestination() {
        var entry = JournalEntry.transfer(TransferId.next(), ANA, LUIS, Money.cop("50000"));
        assertEquals(List.of(LedgerLine.debit(ANA, Money.cop("50000")), LedgerLine.credit(LUIS, Money.cop("50000"))),
                entry.lines());
    }

    @Test
    void rejectsAnUnbalancedEntry() {
        assertInvalid(LedgerLine.debit(ANA, Money.cop("50.00")), LedgerLine.credit(LUIS, Money.cop("49.99")));
    }

    @Test
    void rejectsASingleLine() {
        assertInvalid(LedgerLine.debit(ANA, Money.cop("50")));
    }

    @Test
    void rejectsALineWithoutAmount() {
        Money zero = Money.cop("0");
        assertThrows(IllegalArgumentException.class, () -> LedgerLine.debit(ANA, zero));
    }

    private static void assertInvalid(LedgerLine... lines) {
        var id = UuidV7.next();
        var content = List.of(lines);
        Optional<TransferId> none = Optional.empty();
        assertThrows(IllegalArgumentException.class,
                () -> new JournalEntry(id, JournalEntryType.ADJUSTMENT, none, content));
    }
}
