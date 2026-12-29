package co.com.corebank360.usecase.account;

import co.com.corebank360.model.account.AccountType;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import java.util.Objects;

/** El depósito inicial puede ser cero. */
public record OpenAccountCommand(CustomerId customer, IdempotencyKey key, AccountType type, Money initialDeposit) {
    public OpenAccountCommand {
        Objects.requireNonNull(customer, "customer");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(initialDeposit, "initialDeposit");
        if (!Money.COP.equals(initialDeposit.currency())) {
            throw new BusinessException(ErrorCode.INVALID_ACCOUNT, "Solo se admiten cuentas en COP");
        }
    }
}
