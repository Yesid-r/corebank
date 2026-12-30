package co.com.corebank360.model.reconciliation;

import co.com.corebank360.model.shared.AccountId;
import java.math.BigDecimal;

/** El saldo operativo de una cuenta no coincide con la suma de sus asientos. */
public record Mismatch(AccountId account, BigDecimal operational, BigDecimal ledger) {
}
