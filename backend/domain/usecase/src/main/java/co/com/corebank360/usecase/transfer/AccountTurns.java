package co.com.corebank360.usecase.transfer;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * Limita cuántas transferencias de una misma cuenta trabajan a la vez. PostgreSQL las atiende de una en una, y cada una
 * que espera allá ocupa una conexión: sin este límite, una cuenta muy activa deja sin conexiones a las demás.
 */
class AccountTurns {
    // Bastan pocas: mientras una trabaja, la siguiente ya espera en la base de datos y no se pierde tiempo.
    static final int PER_ACCOUNT = 4;
    private static final Duration PAUSE = Duration.ofMillis(20);
    private static final int ATTEMPTS = 250; // Cinco segundos, lo mismo que se espera por una conexión.

    private final Map<AccountId, Integer> inProgress = new ConcurrentHashMap<>();

    /** Espera su turno sin ocupar una conexión ni un hilo. A los cinco segundos responde que la cuenta está ocupada. */
    <T> Mono<T> run(AccountId source, AccountId destination, Supplier<Mono<T>> work) {
        return Mono.using(() -> take(source, destination), _ -> work.get(), _ -> release(source, destination))
                .retryWhen(Retry.fixedDelay(ATTEMPTS, PAUSE)
                        .filter(NoTurnException.class::isInstance)
                        .onRetryExhaustedThrow((_, _) -> new BusinessException(ErrorCode.ACCOUNT_BUSY,
                                "La cuenta tiene muchas operaciones en curso")));
    }

    private AccountId take(AccountId source, AccountId destination) {
        take(source);
        try {
            take(destination);
        } catch (NoTurnException noTurn) {
            release(source);
            throw noTurn;
        }
        return source; // Mono.using exige un valor; basta con uno.
    }

    private void take(AccountId account) {
        inProgress.compute(account, (_, current) -> {
            if (current != null && current == PER_ACCOUNT) {
                throw new NoTurnException();
            }
            return current == null ? 1 : current + 1;
        });
    }

    private void release(AccountId source, AccountId destination) {
        release(source);
        release(destination);
    }

    private void release(AccountId account) {
        inProgress.computeIfPresent(account, (_, current) -> current == 1 ? null : current - 1);
    }

    int accountsInProgress() {
        return inProgress.size();
    }

    /** Sin traza: se lanza muchas veces por segundo y solo indica que toca esperar. */
    private static final class NoTurnException extends RuntimeException {
        NoTurnException() {
            super(null, null, false, false);
        }
    }
}
