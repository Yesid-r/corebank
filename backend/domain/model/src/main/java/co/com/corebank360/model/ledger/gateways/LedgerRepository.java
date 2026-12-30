package co.com.corebank360.model.ledger.gateways;

import co.com.corebank360.model.ledger.HistoricalBalance;
import co.com.corebank360.model.ledger.JournalEntry;
import co.com.corebank360.model.ledger.Movement;
import co.com.corebank360.model.ledger.RecordedEntry;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.TransferId;
import java.time.Instant;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Solo permite agregar: el ledger no se modifica ni se borra (RN-06). */
public interface LedgerRepository {
    /** Crea el lugar del ledger donde se contabiliza el dinero de una cuenta. */
    Mono<Void> openDeposit(AccountId account, Currency currency);

    Mono<Void> append(JournalEntry entry);

    /**
     * Del más nuevo al más viejo, a partir del siguiente a {@code after}. Falla con {@code INVALID_QUERY} si ese
     * movimiento no es de la cuenta.
     */
    Flux<Movement> movements(AccountId account, Optional<UUID> after, int limit);

    /** El asiento que registró la transferencia. */
    Mono<RecordedEntry> entryOf(TransferId transfer);

    /**
     * La hora con la que se fecharía ahora un asiento de estas cuentas. Una fecha que viene de fuera se compara con
     * esta y no con el reloj de la aplicación: son dos relojes y nunca marcan exactamente lo mismo.
     */
    Mono<Instant> now(AccountId... accounts);

    /**
     * El saldo que aplicaba en {@code effectiveAt}, según lo que el banco sabía en {@code knownAt} (RN-09). Sin una
     * fecha, no se filtra por ella.
     */
    Mono<HistoricalBalance> balanceAt(AccountId account, Optional<Instant> effectiveAt, Optional<Instant> knownAt);
}
