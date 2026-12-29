package co.com.corebank360.model.shared;

import java.util.Objects;
import java.util.UUID;

public record TransferId(UUID value) {
    public TransferId {
        Objects.requireNonNull(value, "value");
    }

    public static TransferId next() {
        return new TransferId(UuidV7.next());
    }
}
