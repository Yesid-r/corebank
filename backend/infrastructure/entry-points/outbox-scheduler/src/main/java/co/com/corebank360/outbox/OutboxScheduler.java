package co.com.corebank360.outbox;

import co.com.corebank360.usecase.event.PublishOutboxUseCase;
import co.com.corebank360.usecase.event.PublishedBatch;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;

/** Repite la publicación mientras la aplicación viva. El siguiente lote empieza cuando termina el anterior. */
@Component
class OutboxScheduler implements SmartLifecycle {
    private static final Logger LOG = LoggerFactory.getLogger(OutboxScheduler.class);

    private final PublishOutboxUseCase publishOutbox;
    private final Duration pollInterval;
    private final Duration retryInterval;
    private final Counter published;
    private final Counter failed;
    private volatile Disposable loop;
    private volatile boolean failing;

    OutboxScheduler(PublishOutboxUseCase publishOutbox, MeterRegistry metrics,
                    @Value("${outbox.poll-interval}") Duration pollInterval,
                    @Value("${outbox.retry-interval}") Duration retryInterval) {
        this.publishOutbox = publishOutbox;
        this.pollInterval = pollInterval;
        this.retryInterval = retryInterval;
        this.published = metrics.counter("corebank.outbox.events", "result", "published");
        this.failed = metrics.counter("corebank.outbox.events", "result", "failed");
    }

    @Override
    public void start() {
        loop = Mono.defer(this::publishAndDecideWait).flatMap(Mono::delay).repeat().subscribe();
    }

    /** Ningún error sale de aquí: uno solo detendría la publicación hasta reiniciar la aplicación. */
    Mono<Duration> publishAndDecideWait() {
        return Mono.defer(publishOutbox::publishBatch)
                .map(this::waitAfter)
                .onErrorResume(error -> {
                    LOG.warn("No se pudo revisar Outbox. Se intentará otra vez en {}", retryInterval, error);
                    return Mono.just(retryInterval);
                });
    }

    private Duration waitAfter(PublishedBatch batch) {
        published.increment(batch.published());
        failed.increment(batch.failed());
        if (batch.failed() > 0) {
            // Se avisa al empezar y al terminar la falla. La métrica cuenta los intentos del medio.
            if (!failing) {
                LOG.warn("{} eventos siguen pendientes. Se intentará cada {}. Primer error: {}", batch.failed(),
                        retryInterval, batch.firstError().map(Throwable::toString).orElse("desconocido"));
            }
            failing = true;
            return retryInterval;
        }
        if (failing && batch.published() > 0) {
            LOG.info("Los eventos vuelven a publicarse");
            failing = false;
        }
        return batch.isFull() ? Duration.ZERO : pollInterval;
    }

    // Al cancelar, la transacción en curso se revierte y sus eventos quedan pendientes.
    @Override
    public void stop() {
        if (loop != null) {
            loop.dispose();
            loop = null;
        }
    }

    @Override
    public boolean isRunning() {
        return loop != null;
    }
}
