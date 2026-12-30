package co.com.corebank360.model.account;

/** El número generado ya existe. No es un error del cliente: se genera otro y se repite. */
public class AccountNumberTakenException extends RuntimeException {
    public AccountNumberTakenException() {
        super("El número de cuenta ya existe");
    }
}
