package co.com.corebank360.model.ledger;

import java.math.BigDecimal;
import java.util.Currency;

/** Saldo calculado desde el ledger. Puede ser negativo: un reverso con fecha pasada cambia lo que ya ocurrió. */
public record HistoricalBalance(BigDecimal amount, Currency currency) {
}
