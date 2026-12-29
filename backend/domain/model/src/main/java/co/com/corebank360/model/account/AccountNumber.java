package co.com.corebank360.model.account;

public record AccountNumber(String value) {
    public AccountNumber {
        if (value == null || !value.matches("\\d{10,20}")) {
            throw new IllegalArgumentException("El número de cuenta debe tener entre 10 y 20 dígitos");
        }
    }
}
