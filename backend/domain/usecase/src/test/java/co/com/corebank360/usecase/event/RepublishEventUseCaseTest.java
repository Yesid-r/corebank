package co.com.corebank360.usecase.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.UuidV7;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class RepublishEventUseCaseTest {
    private static final UUID EVENT = UuidV7.next();

    private final OutboxRepository outbox = mock();
    private final RepublishEventUseCase useCase = new RepublishEventUseCase(outbox);

    @Test
    void leavesTheEventReadyToGoOutAgain() {
        when(outbox.markPending(EVENT)).thenReturn(Mono.just(true));

        StepVerifier.create(useCase.republish(EVENT)).verifyComplete();
    }

    @Test
    void anUnknownEventIsAnError() {
        when(outbox.markPending(EVENT)).thenReturn(Mono.just(false));

        var error = assertThrows(BusinessException.class, useCase.republish(EVENT)::block);
        assertEquals(ErrorCode.EVENT_NOT_FOUND, error.code());
    }
}
