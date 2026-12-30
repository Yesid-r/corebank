package co.com.corebank360.model.customer;

import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import java.util.Locale;

/** Se normaliza al crearlo: "1.000.001" y "1000001" son la misma persona y no pueden registrarse dos veces. */
public record DocumentNumber(String type, String value) {
    public DocumentNumber {
        type = normalize(type);
        value = normalize(value);
        if (!type.matches("CC|CE|PA|NIT") || !value.matches("[A-Z0-9]{4,20}")) {
            throw new BusinessException(ErrorCode.INVALID_CUSTOMER, "El tipo o el número de documento no es válido");
        }
    }

    private static String normalize(String text) {
        return text == null ? "" : text.replaceAll("[.\\s-]", "").toUpperCase(Locale.ROOT);
    }

    /** No expone el número: este valor puede terminar en un log. */
    @Override
    public String toString() {
        return type + " ***";
    }
}
