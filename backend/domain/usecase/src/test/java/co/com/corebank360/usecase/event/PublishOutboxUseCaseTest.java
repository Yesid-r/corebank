package co.com.corebank360.usecase.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.event.PendingEvent;
import co.com.corebank360.model.event.gateways.EventsGateway;
import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.shared.UuidV7;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class PublishOutboxUseCaseTest {
    private static final IllegalStateException NO_ANSWER = new IllegalStateException("sin respuesta");

    private final OutboxRepository outbox = mock();
    private final EventsGateway events = mock();
    private final UnitOfWork unitOfWork = new UnitOfWork() {
        @Override
        public <T> Mono<T> execute(Supplier<Mono<T>> work) {
            return work.get();
        }
    };
    private final PublishOutboxUseCase useCase = new PublishOutboxUseCase(unitOfWork, outbox, events);

    @Test
    void marksOnlyWhatRabbitConfirmed() {
        PendingEvent good = event();
        PendingEvent bad = event();
        when(outbox.takePending(100)).thenReturn(Flux.just(bad, good));
        when(events.publish(good)).thenReturn(Mono.empty());
        when(events.publish(bad)).thenReturn(Mono.error(NO_ANSWER));
        when(outbox.markPublished(any())).thenReturn(Mono.empty());

        PublishedBatch batch = useCase.publishBatch().block();

        verify(outbox).markPublished(List.of(good.eventId()));
        assertEquals(new PublishedBatch(1, 1, Optional.of(NO_ANSWER)), batch);
    }

    @Test
    void marksNothingWhenNothingWasPublished() {
        PendingEvent bad = event();
        when(outbox.takePending(100)).thenReturn(Flux.just(bad));
        when(events.publish(bad)).thenReturn(Mono.error(NO_ANSWER));

        assertEquals(new PublishedBatch(0, 1, Optional.of(NO_ANSWER)), useCase.publishBatch().block());
        verify(outbox, never()).markPublished(any());
    }

    @Test
    void aFullBatchAnnouncesThatMoreMayBeWaiting() {
        when(outbox.takePending(100)).thenReturn(Flux.fromStream(Stream.generate(PublishOutboxUseCaseTest::event).limit(100)));
        when(events.publish(any())).thenReturn(Mono.empty());
        when(outbox.markPublished(any())).thenReturn(Mono.empty());

        assertTrue(useCase.publishBatch().block().isFull());
        assertFalse(new PublishedBatch(99, 0, Optional.empty()).isFull());
    }

    private static PendingEvent event() {
        return new PendingEvent(UuidV7.next(), "transfer.completed", "{}", Instant.EPOCH);
    }
}
