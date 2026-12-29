package co.com.corebank360.r2dbc;

import co.com.corebank360.model.shared.gateways.UnitOfWork;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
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
    private final Counter retries;

    public ReactiveUnitOfWork(TransactionalOperator transaction, MeterRegistry metrics) {
        this.transaction = transaction;
        this.retries = metrics.counter("corebank.transaction.retries");
    }

    @Override
    public <T> Mono<T> execute(Supplier<Mono<T>> work) {
        return Mono.defer(work)
                .as(transaction::transactional)
                .retryWhen(Retry.max(MAX_RETRIES)
                        .filter(PostgresErrors::isDeadlock)
                        .doBeforeRetry(signal -> retries.increment())
                        .onRetryExhaustedThrow((spec, signal) -> signal.failure()));
    }
}
