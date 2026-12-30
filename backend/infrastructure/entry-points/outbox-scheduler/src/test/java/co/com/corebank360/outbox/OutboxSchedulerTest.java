package co.com.corebank360.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.com.corebank360.usecase.event.PublishOutboxUseCase;
import co.com.corebank360.usecase.event.PublishedBatch;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class OutboxSchedulerTest {
    private static final Duration POLL = Duration.ofMillis(10);
    private static final Duration RETRY = Duration.ofMillis(20);

    private final PublishOutboxUseCase publishOutbox = mock();
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final OutboxScheduler scheduler = new OutboxScheduler(publishOutbox, metrics, POLL, RETRY);

    @Test
    void theWaitDependsOnTheResult() {
        assertEquals(POLL, waitAfter(new PublishedBatch(3, 0, Optional.empty())));
        assertEquals(Duration.ZERO, waitAfter(new PublishedBatch(100, 0, Optional.empty())));
        assertEquals(RETRY, waitAfter(new PublishedBatch(1, 2, Optional.of(new IllegalStateException("caído")))));
        assertEquals(104, metrics.counter("corebank.outbox.events", "result", "published").count());
        assertEquals(2, metrics.counter("corebank.outbox.events", "result", "failed").count());
    }

    @Test
    void anErrorDoesNotEndTheLoop() {
        when(publishOutbox.publishBatch())
                .thenThrow(new IllegalStateException("antes de empezar"))
                .thenReturn(Mono.error(new IllegalStateException("sin base de datos")))
                .thenReturn(Mono.just(new PublishedBatch(0, 0, Optional.empty())));

        scheduler.start();
        verify(publishOutbox, timeout(2_000).atLeast(4)).publishBatch();
        scheduler.stop();

        assertFalse(scheduler.isRunning());
    }

    private Duration waitAfter(PublishedBatch batch) {
        when(publishOutbox.publishBatch()).thenReturn(Mono.just(batch));
        return scheduler.publishAndDecideWait().block();
    }
}
