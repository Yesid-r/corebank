package co.com.corebank360.model.ledger;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;

/** El importe siempre es positivo; el lado indica la dirección, vista desde el banco. */
public record LedgerLine(LedgerAccountRef account, EntrySide side, Money amount) {
    public LedgerLine {
        if (account == null || side == null || amount == null || !amount.isPositive()) {
            throw new IllegalArgumentException("Una línea necesita cuenta, lado e importe mayor que cero");
        }
    }

    public static LedgerLine debit(AccountId account, Money amount) {
        return new LedgerLine(new LedgerAccountRef.CustomerDeposit(account), EntrySide.DEBIT, amount);
    }

    public static LedgerLine credit(AccountId account, Money amount) {
        return new LedgerLine(new LedgerAccountRef.CustomerDeposit(account), EntrySide.CREDIT, amount);
    }
}
