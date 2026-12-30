package co.com.corebank360.r2dbc;

import static co.com.corebank360.r2dbc.TestBank.count;
import static co.com.corebank360.r2dbc.TestBank.openAccount;
import static co.com.corebank360.r2dbc.TestBank.owner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.com.corebank360.model.event.TransferCompleted;
import co.com.corebank360.model.event.gateways.EventsGateway;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.usecase.event.PublishOutboxUseCase;
import co.com.corebank360.usecase.event.PublishedBatch;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

@Timeout(60)
class PublishOutboxIntegrationTest {
    private static final TestBank BANK = new TestBank(Duration.ofSeconds(2));

    private final Queue<UUID> sent = new ConcurrentLinkedQueue<>();

    @AfterAll
    static void close() {
        BANK.pool.dispose();
    }

    @BeforeEach
    void emptyOutbox() {
        owner.update("UPDATE outbox_event SET published_at = now() WHERE published_at IS NULL");
    }

    @Test
    void twoPublishersAtOnceShareTheEventsWithoutRepeating() {
        List<UUID> events = saveEvents(150);
        // El primero no recibe respuesta de RabbitMQ hasta que el segundo haya terminado su lote.
        Sinks.Empty<Void> secondFinished = Sinks.empty();
        Sinks.Empty<Void> firstTookItsBatch = Sinks.empty();
        var first = publisher(event -> {
            firstTookItsBatch.tryEmitEmpty();
            return secondFinished.asMono().then(send(event.eventId()));
        }).publishBatch().toFuture();
        firstTookItsBatch.asMono().block();

        PublishedBatch second = publisher(event -> send(event.eventId())).publishBatch().block();
        assertEquals(events.subList(100, 150), sorted());
        secondFinished.tryEmitEmpty();

        assertEquals(50, second.published());
        assertEquals(100, first.join().published());
        assertEquals(events, sorted());
        assertEquals(0, count("outbox_event WHERE published_at IS NULL"));
    }

    @Test
    void onlyTheEventsThatWereSentAreMarked() {
        List<UUID> events = saveEvents(3);
        UUID broken = events.get(1);

        PublishedBatch batch = publisher(event -> event.eventId().equals(broken)
                ? Mono.error(new IllegalStateException("sin confirmación")) : send(event.eventId())).publishBatch().block();

        assertEquals(2, batch.published());
        assertEquals(1, batch.failed());
        assertEquals(broken, owner.queryForObject("SELECT event_id FROM outbox_event WHERE published_at IS NULL",
                UUID.class));
    }

    @Test
    void aSlowBrokerDoesNotStopTransfers() {
        saveEvents(1);
        Sinks.Empty<Void> brokerAnswers = Sinks.empty();
        Sinks.Empty<Void> publishing = Sinks.empty();
        var batch = publisher(event -> {
            publishing.tryEmitEmpty();
            return brokerAnswers.asMono();
        }).publishBatch().toFuture();
        publishing.asMono().block();

        var transfer = BANK.executeTransfer()
                .execute(openAccount("100.00").sends("10", openAccount("0"), "rabbit-lento")).block();

        assertTrue(transfer.isCompleted());
        brokerAnswers.tryEmitEmpty();
        assertEquals(1, batch.join().published());
    }

    private Mono<Void> send(UUID eventId) {
        return Mono.fromRunnable(() -> sent.add(eventId));
    }

    private List<UUID> sorted() {
        return sent.stream().sorted(Comparator.comparing(UUID::toString)).toList();
    }

    private static PublishOutboxUseCase publisher(EventsGateway events) {
        return new PublishOutboxUseCase(new ReactiveUnitOfWork(BANK.transaction, new SimpleMeterRegistry()),
                BANK.repositories().outbox(), events);
    }

    private static List<UUID> saveEvents(int quantity) {
        var outbox = BANK.repositories().outbox();
        return Flux.range(0, quantity)
                .map(i -> TransferCompleted.of(TransferId.next(), AccountId.next(), AccountId.next(),
                        Money.cop("80.00"), Instant.now()))
                .concatMap(event -> outbox.save(event).thenReturn(event.eventId()))
                .collectList().map(ids -> ids.stream()
                        .sorted(Comparator.comparing(UUID::toString)).toList()).block();
    }
}
