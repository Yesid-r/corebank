package co.com.corebank360.usecase.event;

import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import java.util.UUID;
import reactor.core.publisher.Mono;

/** Vuelve a enviar un evento cuando ya se corrigió lo que impedía procesarlo. Quien ya lo procesó lo ignora. */
public class RepublishEventUseCase {
    private final OutboxRepository outbox;

    public RepublishEventUseCase(OutboxRepository outbox) {
        this.outbox = outbox;
    }

    public Mono<Void> republish(UUID eventId) {
        return outbox.markPending(eventId)
                .flatMap(exists -> exists ? Mono.empty()
                        : Mono.error(new BusinessException(ErrorCode.EVENT_NOT_FOUND, "El evento no existe")));
    }
}
