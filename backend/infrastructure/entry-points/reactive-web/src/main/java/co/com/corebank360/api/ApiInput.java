package co.com.corebank360.api;

import co.com.corebank360.api.error.InvalidRequestException;
import co.com.corebank360.model.shared.Money;
import java.math.BigDecimal;
import java.util.Currency;

/** Convierte lo que llega en el JSON, sin confiar en que venga completo. */
final class ApiInput {
    private ApiInput() {
    }

    static <T> T required(T value, String field) {
        if (value == null) {
            throw new InvalidRequestException("Falta el campo " + field);
        }
        return value;
    }

    /** El importe llega como texto: un número de JavaScript pierde precisión con importes grandes. */
    static Money money(String amount, String currency, String field) {
        if (!required(amount, field).matches("[0-9]{1,17}(\\.[0-9]{1,2})?")) {
            throw new InvalidRequestException("El campo " + field + " no es un importe válido");
        }
        return new Money(new BigDecimal(amount), currency(required(currency, "currency")));
    }

    private static Currency currency(String code) {
        try {
            return Currency.getInstance(code);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("La moneda no existe");
        }
    }
}
