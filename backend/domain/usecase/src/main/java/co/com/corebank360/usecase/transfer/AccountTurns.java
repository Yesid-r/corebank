package co.com.corebank360.usecase.transfer;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Limita cuántas transferencias de una misma cuenta trabajan a la vez. PostgreSQL las atiende de una en una, y cada una
 * que espera allá ocupa una conexión: sin este límite, una cuenta muy activa deja sin conexiones a las demás.
 *
 * <p>Se atiende por orden de llegada. Si cada una reintentara por su cuenta, alguna podría perder siempre.
 */
class AccountTurns {
    // Bastan pocas: mientras una trabaja, la siguiente ya espera en la base de datos y no se pierde tiempo.
    static final int PER_ACCOUNT = 4;
    private static final Duration PATIENCE = Duration.ofSeconds(5); // Lo mismo que se espera por una conexión.

    // Los dos se usan solo dentro de synchronized: son unas pocas operaciones en memoria, no una espera.
    private final Map<AccountId, Integer> inProgress = new HashMap<>();
    private final Set<Turn> waiting = new LinkedHashSet<>();

    /** Espera su turno sin ocupar una conexión ni un hilo. A los cinco segundos responde que la cuenta está ocupada. */
    <T> Mono<T> run(AccountId source, AccountId destination, Supplier<Mono<T>> work) {
        return Mono.using(() -> arrive(source, destination),
                turn -> turn.granted.asMono()
                        .timeout(PATIENCE)
                        .onErrorMap(TimeoutException.class, _ -> new BusinessException(ErrorCode.ACCOUNT_BUSY,
                                "La cuenta tiene muchas operaciones en curso"))
                        .then(Mono.defer(work)),
                this::leave);
    }

    private Turn arrive(AccountId source, AccountId destination) {
        var turn = new Turn(source, destination);
        List<Turn> next;
        synchronized (this) {
            waiting.add(turn);
            next = grantInOrder();
        }
        announce(next);
        return turn;
    }

    // Pasa siempre por aquí: al terminar, al fallar, al cansarse de esperar o si el cliente se desconecta.
    private void leave(Turn turn) {
        List<Turn> next;
        synchronized (this) {
            if (!waiting.remove(turn)) {
                turn.accounts.forEach(account ->
                        inProgress.computeIfPresent(account, (_, current) -> current == 1 ? null : current - 1));
            }
            next = grantInOrder();
        }
        announce(next);
    }

    // Cada cuenta llena tiene su fila, y quien se pone en ella conserva el puesto. En las cuentas que nunca encontró
    // llenas no aparta nada: quien espera para pagarle a un comercio ocupado puede hacer otra transferencia mientras.
    private List<Turn> grantInOrder() {
        List<Turn> granted = new ArrayList<>();
        Set<AccountId> withLine = new HashSet<>();
        for (Turn turn : waiting) {
            var full = turn.accounts.stream()
                    .filter(account -> withLine.contains(account) || !hasRoom(account))
                    .toList();
            if (full.isEmpty()) {
                turn.accounts.forEach(account -> inProgress.merge(account, 1, Integer::sum));
                granted.add(turn);
            } else {
                turn.inLine.addAll(full);
                withLine.addAll(turn.inLine);
            }
        }
        granted.forEach(waiting::remove);
        return granted;
    }

    private boolean hasRoom(AccountId account) {
        return inProgress.getOrDefault(account, 0) < PER_ACCOUNT;
    }

    // Fuera de synchronized: avisar pone a trabajar a la siguiente en este mismo hilo.
    private static void announce(List<Turn> granted) {
        granted.forEach(turn -> turn.granted.tryEmitEmpty());
    }

    synchronized int accountsInProgress() {
        return inProgress.size();
    }

    /** Una clase y no un record: dos solicitudes iguales son dos turnos distintos. */
    private static final class Turn {
        private final List<AccountId> accounts;
        private final Set<AccountId> inLine = new HashSet<>();
        private final Sinks.One<Void> granted = Sinks.one();

        Turn(AccountId source, AccountId destination) {
            this.accounts = List.of(source, destination);
        }
    }
}
