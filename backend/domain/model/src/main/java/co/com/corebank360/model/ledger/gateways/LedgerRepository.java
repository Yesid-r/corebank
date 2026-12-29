package co.com.corebank360.model.ledger.gateways;

import co.com.corebank360.model.ledger.JournalEntry;
import reactor.core.publisher.Mono;

/** Solo permite agregar: el ledger no se modifica ni se borra (RN-06). */
public interface LedgerRepository {
    Mono<Void> append(JournalEntry entry);
}
