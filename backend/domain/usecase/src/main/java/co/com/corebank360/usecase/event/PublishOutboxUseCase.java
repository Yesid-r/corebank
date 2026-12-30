package co.com.corebank360.usecase.event;

import co.com.corebank360.model.event.PendingEvent;
import co.com.corebank360.model.event.gateways.EventsGateway;
import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.shared.gateways.UnitOfWork;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Publica un lote de eventos pendientes. Si el proceso cae después de publicar y antes de confirmar, el evento
 * sale otra vez con el mismo identificador: se entrega al menos una vez, nunca cero.
 *
 * <p>Es la única transacción que espera a RabbitMQ. Puede hacerlo porque solo bloquea filas de Outbox que nadie
 * más necesita; una transferencia agrega filas nuevas y no espera por ellas.
 */
public class PublishOutboxUseCase {
    public static final int BATCH_SIZE = 100;

    private final UnitOfWork unitOfWork;
    private final OutboxRepository outbox;
    private final EventsGateway events;

    public PublishOutboxUseCase(UnitOfWork unitOfWork, OutboxRepository outbox, EventsGateway events) {
        this.unitOfWork = unitOfWork;
        this.outbox = outbox;
        this.events = events;
    }

    public Mono<PublishedBatch> publishBatch() {
        return unitOfWork.execute(() -> outbox.takePending(BATCH_SIZE)
                .collectList()
                .flatMap(this::publishAll));
    }

    // Todos a la vez: si RabbitMQ no responde, el lote espera un solo tiempo límite y no uno por evento.
    private Mono<PublishedBatch> publishAll(List<PendingEvent> pending) {
        return Flux.fromIterable(pending)
                .flatMap(this::attempt, BATCH_SIZE)
                .collectList()
                .flatMap(attempts -> {
                    List<UUID> published = attempts.stream().filter(Attempt::succeeded).map(Attempt::eventId).toList();
                    var firstError = attempts.stream().map(Attempt::error).filter(Objects::nonNull).findFirst();
                    var batch = new PublishedBatch(published.size(), attempts.size() - published.size(), firstError);
                    return published.isEmpty() ? Mono.just(batch)
                            : outbox.markPublished(published).thenReturn(batch);
                });
    }

    // Un evento que falla queda pendiente y no impide marcar los que sí salieron.
    private Mono<Attempt> attempt(PendingEvent event) {
        return events.publish(event)
                .thenReturn(new Attempt(event.eventId(), null))
                .onErrorResume(error -> Mono.just(new Attempt(event.eventId(), error)));
    }

    private record Attempt(UUID eventId, Throwable error) {
        boolean succeeded() {
            return error == null;
        }
    }
}
