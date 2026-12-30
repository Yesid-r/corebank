package co.com.corebank360.api.error;

/** La solicitud no se entiende. Su mensaje se muestra al cliente: no debe repetir los datos recibidos. */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) {
        super(message);
    }
}
