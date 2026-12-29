package co.com.corebank360.r2dbc;

import reactor.core.publisher.Mono;

final class Rows {
    private Rows() {
    }

    /** Un UPDATE o INSERT que no toca las filas esperadas no falla por sí solo. Aquí se convierte en error. */
    static Mono<Void> requireExactly(long expected, long actual, String operation) {
        return actual == expected ? Mono.empty()
                : Mono.error(new IllegalStateException("Se esperaban " + expected + " filas al " + operation
                        + " y fueron " + actual));
    }
}
