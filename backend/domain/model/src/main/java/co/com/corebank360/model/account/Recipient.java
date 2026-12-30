package co.com.corebank360.model.account;

import co.com.corebank360.model.shared.AccountId;
import java.util.Arrays;
import java.util.stream.Collectors;

/** A quién pertenece un número de cuenta, con lo justo para que quien envía confirme que no se equivocó. */
public record Recipient(AccountId account, String maskedName) {
    /** Ana Prueba queda como A*** P***. */
    public static Recipient of(AccountId account, String fullName) {
        return new Recipient(account, Arrays.stream(fullName.strip().split("\\s+"))
                .map(word -> word.substring(0, word.offsetByCodePoints(0, 1)) + "***")
                .collect(Collectors.joining(" ")));
    }
}
