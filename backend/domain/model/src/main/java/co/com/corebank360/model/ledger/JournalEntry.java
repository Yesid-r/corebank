package co.com.corebank360.model.ledger;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Asiento por registrar. Si existe, está equilibrado (RN-05). Sus fechas las pone la base de datos (RN-09). */
public record JournalEntry(UUID id, JournalEntryType type, Optional<TransferId> transferId, List<LedgerLine> lines) {
    public JournalEntry {
        lines = List.copyOf(lines);
        if (lines.size() < 2) {
            throw new IllegalArgumentException("Un asiento necesita al menos dos líneas");
        }
        if (!total(lines, EntrySide.DEBIT).equals(total(lines, EntrySide.CREDIT))) {
            throw new IllegalArgumentException("Los débitos y los créditos del asiento no coinciden");
        }
        if ((type == JournalEntryType.TRANSFER) != transferId.isPresent()) {
            throw new IllegalArgumentException("Solo un asiento de transferencia se asocia a una transferencia");
        }
    }

    /** Debitar un depósito reduce lo que el banco le debe al origen; acreditarlo aumenta lo que le debe al destino. */
    public static JournalEntry transfer(TransferId transfer, AccountId source, AccountId destination, Money amount) {
        return new JournalEntry(UuidV7.next(), JournalEntryType.TRANSFER, Optional.of(transfer),
                List.of(LedgerLine.debit(source, amount), LedgerLine.credit(destination, amount)));
    }

    /** El dinero inicial de una cuenta sale de Fondeo: ningún saldo nace fuera del ledger (RN-11). */
    public static JournalEntry opening(AccountId account, Money amount) {
        return new JournalEntry(UuidV7.next(), JournalEntryType.OPENING, Optional.empty(),
                List.of(new LedgerLine(new LedgerAccountRef.Funding(), EntrySide.DEBIT, amount),
                        LedgerLine.credit(account, amount)));
    }

    private static Money total(List<LedgerLine> lines, EntrySide side) {
        return lines.stream()
                .filter(line -> line.side() == side)
                .map(LedgerLine::amount)
                .reduce(Money.zero(lines.getFirst().amount().currency()), Money::plus);
    }
}
