package co.com.corebank360.model.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/** Importe exacto, nunca negativo. Rechaza lo que no cabe en dos decimales en vez de redondearlo (RN-01). */
public record Money(BigDecimal amount, Currency currency) {
    public static final Currency COP = Currency.getInstance("COP");
    private static final int SCALE = 2;
    private static final int MAX_INTEGER_DIGITS = 17;

    public Money {
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(currency, "currency");
        amount = normalize(amount);
    }

    public static Money cop(String amount) {
        return new Money(new BigDecimal(amount), COP);
    }

    public static Money zero(Currency currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    public Money plus(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("No se pueden sumar monedas distintas");
        }
        return new Money(amount.add(other.amount), currency);
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    // Fijar la escala hace iguales 10.0 y 10.00, que para BigDecimal.equals son distintos.
    private static BigDecimal normalize(BigDecimal amount) {
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("El importe no puede ser negativo");
        }
        // Se revisa antes de setScale: 1E+1000000000 agotaría la memoria al expandirse.
        if ((long) amount.precision() - amount.scale() > MAX_INTEGER_DIGITS) {
            throw new IllegalArgumentException("El importe es demasiado grande");
        }
        try {
            return amount.setScale(SCALE, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("El importe admite máximo dos decimales", e);
        }
    }
}
