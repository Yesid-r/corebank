package co.com.corebank360.model.account;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import java.time.Instant;

/** Dinero disponible ahora. {@code updatedAt} es la fecha del último cambio. */
public record Balance(AccountId account, Money available, Instant updatedAt) {
}
