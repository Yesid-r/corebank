package co.com.corebank360.model.customer;

public record DocumentNumber(String type, String value) {
    public DocumentNumber {
        if (type == null || type.isBlank() || value == null || value.isBlank()) {
            throw new IllegalArgumentException("El documento necesita tipo y número");
        }
    }

    /** No expone el número: este valor puede terminar en un log. */
    @Override
    public String toString() {
        return type + " ***";
    }
}
