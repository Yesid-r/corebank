package co.com.corebank360.model.account;

import co.com.corebank360.model.shared.Money;

/** Una cuenta con el dinero que tiene ahora. */
public record AccountSummary(Account account, Money available) {
}
