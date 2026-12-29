package co.com.corebank360.model.account;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.CustomerId;
import java.time.Instant;
import java.util.Currency;

public record Account(AccountId id, CustomerId customerId, AccountNumber number, AccountType type,
                      Currency currency, AccountStatus status, Instant createdAt) {
    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    public boolean belongsTo(CustomerId customer) {
        return customerId.equals(customer);
    }
}
