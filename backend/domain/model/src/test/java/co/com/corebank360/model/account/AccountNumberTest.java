package co.com.corebank360.model.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class AccountNumberTest {

    @Test
    void generatedNumbersHaveTwelveDigits() {
        assertTrue(AccountNumber.random().value().matches("[1-9][0-9]{11}"));
    }

    @Test
    void itsTextOnlyShowsTheLastFourDigits() {
        assertEquals("***6789", new AccountNumber("123456789".concat("6789")).toString());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"123", "12345678901a", "123456789012345678901"})
    void rejectsInvalidNumbers(String value) {
        assertThrows(IllegalArgumentException.class, () -> new AccountNumber(value));
    }
}
