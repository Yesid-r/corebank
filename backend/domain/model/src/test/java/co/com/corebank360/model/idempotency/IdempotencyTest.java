package co.com.corebank360.model.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.com.corebank360.model.shared.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class IdempotencyTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "corta", "con espacio", "salto\nde-linea"})
    void rejectsUnsafeKeys(String value) {
        assertThrows(BusinessException.class, () -> new IdempotencyKey(value));
    }

    @Test
    void fingerprintDependsOnEveryPart() {
        assertEquals(Fingerprint.of("a", "b"), Fingerprint.of("a", "b"));
        assertNotEquals(Fingerprint.of("a", "b"), Fingerprint.of("b", "a"));
        assertNotEquals(Fingerprint.of("ab", "c"), Fingerprint.of("a", "bc"));
    }
}
