package co.com.corebank360.model.shared;

import java.util.Objects;
import java.util.UUID;

public record CustomerId(UUID value) {
    public CustomerId {
        Objects.requireNonNull(value, "value");
    }

    public static CustomerId next() {
        return new CustomerId(UuidV7.next());
    }
}
