package co.com.corebank360.model.ledger.gateways;

import co.com.corebank360.model.ledger.JournalEntry;
import co.com.corebank360.model.shared.AccountId;
import java.util.Currency;
import reactor.core.publisher.Mono;

/** Solo permite agregar: el ledger no se modifica ni se borra (RN-06). */
public interface LedgerRepository {
    /** Crea el lugar del ledger donde se contabiliza el dinero de una cuenta. */
    Mono<Void> openDeposit(AccountId account, Currency currency);

    Mono<Void> append(JournalEntry entry);
}
