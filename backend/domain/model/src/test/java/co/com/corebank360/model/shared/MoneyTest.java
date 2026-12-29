package co.com.corebank360.model.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    @Test
    void sameAmountWithDifferentScaleIsEqual() {
        assertEquals(Money.cop("10.00"), Money.cop("10.0"));
        assertEquals(Money.cop("10.00").hashCode(), Money.cop("1E1").hashCode());
    }

    @Test
    void addsWithoutLosingCents() {
        assertEquals(Money.cop("0.30"), Money.cop("0.10").plus(Money.cop("0.20")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.005", "-0.01", "100000000000000000", "1E+1000000000"})
    void rejectsWhatItCannotRepresent(String amount) {
        assertThrows(IllegalArgumentException.class, () -> Money.cop(amount));
    }

    @Test
    void acceptsTheLargestAmountTheDatabaseCanStore() {
        assertEquals("99999999999999999.99", Money.cop("99999999999999999.99").amount().toPlainString());
    }

    @Test
    void doesNotMixCurrencies() {
        Money dollars = Money.zero(Currency.getInstance("USD"));
        Money pesos = Money.cop("1");
        assertThrows(IllegalArgumentException.class, () -> pesos.plus(dollars));
    }
}
