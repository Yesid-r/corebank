package co.com.corebank360.api;

import co.com.corebank360.usecase.event.RepublishEventUseCase;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class EventController {
    private final RepublishEventUseCase republishEvent;

    EventController(RepublishEventUseCase republishEvent) {
        this.republishEvent = republishEvent;
    }

    // 202: el evento queda aceptado para salir, pero todavía no salió.
    @PostMapping("/api/v1/events/{eventId}/republish")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Mono<Void> republish(@PathVariable("eventId") UUID eventId) {
        return republishEvent.republish(eventId);
    }
}
