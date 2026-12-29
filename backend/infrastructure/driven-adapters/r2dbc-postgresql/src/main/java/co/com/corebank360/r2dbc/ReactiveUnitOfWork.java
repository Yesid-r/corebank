package co.com.corebank360.r2dbc;

import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/** Abre la transacción y la repite completa si PostgreSQL la eligió para romper un deadlock (ADR-003). */
@Component
public class ReactiveUnitOfWork implements UnitOfWork {
    private static final int MAX_RETRIES = 3;

    private final TransactionalOperator transaction;

    public ReactiveUnitOfWork(TransactionalOperator transaction) {
        this.transaction = transaction;
    }

    @Override
    public <T> Mono<T> execute(Supplier<Mono<T>> work) {
        return Mono.defer(work)
                .as(transaction::transactional)
                .retryWhen(Retry.max(MAX_RETRIES)
                        .filter(PostgresErrors::isDeadlock)
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()));
    }
}
