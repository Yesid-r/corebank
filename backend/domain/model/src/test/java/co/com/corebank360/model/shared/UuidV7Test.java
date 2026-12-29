package co.com.corebank360.model.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UuidV7Test {

    @Test
    void hasVersionVariantAndTimestamp() {
        long now = 1_798_502_400_123L;
        var id = UuidV7.at(now);
        assertEquals(7, id.version());
        assertEquals(2, id.variant());
        assertEquals(now, id.getMostSignificantBits() >>> 16);
    }

    @Test
    void laterIdsSortAfterEarlierOnes() {
        assertTrue(UuidV7.at(1_000).toString().compareTo(UuidV7.at(1_001).toString()) < 0);
    }

    @Test
    void idsFromTheSameMillisecondDiffer() {
        assertNotEquals(UuidV7.at(1_000), UuidV7.at(1_000));
    }
}
