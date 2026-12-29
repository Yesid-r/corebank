package co.com.corebank360.model.shared;

import java.util.Objects;
import java.util.UUID;

public record AccountId(UUID value) {
    public AccountId {
        Objects.requireNonNull(value, "value");
    }

    public static AccountId next() {
        return new AccountId(UuidV7.next());
    }
}
