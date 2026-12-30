package co.com.corebank360.model.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import java.time.Instant;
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

    @Test
    void aReversalReturnsTheMoneyAndNamesTheOriginal() {
        var original = UuidV7.next();
        var yesterday = Optional.of(Instant.parse("2026-12-29T15:00:00Z"));

        var entry = JournalEntry.reversal(original, ANA, LUIS, Money.cop("50"), yesterday);

        assertEquals(List.of(LedgerLine.debit(LUIS, Money.cop("50")), LedgerLine.credit(ANA, Money.cop("50"))),
                entry.lines());
        assertEquals(Optional.of(original), entry.reverses());
        assertEquals(yesterday, entry.effectiveAt());
    }

    @Test
    void onlyAReversalNamesAnOriginalAndItAlwaysDoes() {
        var lines = List.of(LedgerLine.debit(ANA, Money.cop("50")), LedgerLine.credit(LUIS, Money.cop("50")));
        var id = UuidV7.next();
        Optional<TransferId> none = Optional.empty();
        assertThrows(IllegalArgumentException.class,
                () -> new JournalEntry(id, JournalEntryType.REVERSAL, none, lines));
        var original = Optional.of(UuidV7.next());
        Optional<Instant> now = Optional.empty();
        assertThrows(IllegalArgumentException.class,
                () -> new JournalEntry(id, JournalEntryType.ADJUSTMENT, none, lines, original, now));
    }

    private static void assertInvalid(LedgerLine... lines) {
        var id = UuidV7.next();
        var content = List.of(lines);
        Optional<TransferId> none = Optional.empty();
        assertThrows(IllegalArgumentException.class,
                () -> new JournalEntry(id, JournalEntryType.ADJUSTMENT, none, content));
    }
}
