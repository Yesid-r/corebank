package co.com.corebank360.r2dbc;

import io.r2dbc.spi.R2dbcException;

final class PostgresErrors {
    private static final String DEADLOCK_DETECTED = "40P01";
    private static final String LOCK_NOT_AVAILABLE = "55P03";

    private PostgresErrors() {
    }

    static boolean isDeadlock(Throwable error) {
        return hasState(error, DEADLOCK_DETECTED);
    }

    static boolean isLockTimeout(Throwable error) {
        return hasState(error, LOCK_NOT_AVAILABLE);
    }

    // Spring envuelve el error original, así que hay que buscarlo en la cadena de causas.
    private static boolean hasState(Throwable error, String state) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof R2dbcException exception && state.equals(exception.getSqlState())) {
                return true;
            }
        }
        return false;
    }
}
