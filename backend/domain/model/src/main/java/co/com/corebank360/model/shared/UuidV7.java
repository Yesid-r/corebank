package co.com.corebank360.model.shared;

import java.security.SecureRandom;
import java.util.UUID;

/** UUID versión 7 (RFC 9562): los primeros 48 bits son la hora, así que los índices crecen en orden. */
public final class UuidV7 {
    private static final SecureRandom RANDOM = new SecureRandom();

    private UuidV7() {
    }

    public static UUID next() {
        return at(System.currentTimeMillis());
    }

    static UUID at(long epochMillis) {
        long version = 0x7000L;
        long variant = 0x8000000000000000L;
        long high = (epochMillis << 16) | version | (RANDOM.nextLong() & 0x0FFFL);
        long low = variant | (RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL);
        return new UUID(high, low);
    }
}
