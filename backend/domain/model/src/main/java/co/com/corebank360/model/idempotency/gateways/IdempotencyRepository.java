package co.com.corebank360.model.idempotency.gateways;

import co.com.corebank360.model.idempotency.Fingerprint;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.idempotency.IdempotencyRecord;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.TransferId;
import reactor.core.publisher.Mono;

public interface IdempotencyRepository {
    /** Devuelve {@code false} si la clave ya existía. Si otra transacción la está usando, espera a que termine. */
    Mono<Boolean> reserve(CustomerId customer, IdempotencyKey key, Fingerprint fingerprint);

    Mono<Void> complete(CustomerId customer, IdempotencyKey key, TransferId transfer);

    Mono<Void> complete(CustomerId customer, IdempotencyKey key, AccountId openedAccount);

    Mono<IdempotencyRecord> find(CustomerId customer, IdempotencyKey key);
}
