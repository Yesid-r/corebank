package co.com.corebank360.model.account;

import java.security.SecureRandom;

public record AccountNumber(String value) {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long FIRST = 100_000_000_000L;
    private static final long LAST_EXCLUSIVE = 1_000_000_000_000L;

    public AccountNumber {
        if (value == null || !value.matches("[0-9]{10,20}")) {
            throw new IllegalArgumentException("El número de cuenta debe tener entre 10 y 20 dígitos");
        }
    }

    /** Doce dígitos al azar. Un consecutivo revelaría cuántas cuentas hay y cuál es la siguiente. */
    public static AccountNumber random() {
        return new AccountNumber(Long.toString(RANDOM.nextLong(FIRST, LAST_EXCLUSIVE)));
    }

    /** Solo los últimos cuatro dígitos: este valor puede terminar en un log. */
    @Override
    public String toString() {
        return "***" + value.substring(value.length() - 4);
    }
}
