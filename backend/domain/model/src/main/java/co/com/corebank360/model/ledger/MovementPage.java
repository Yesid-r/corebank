package co.com.corebank360.model.ledger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code next} es el último movimiento de la página: la siguiente empieza justo después. Vacío si no hay más. */
public record MovementPage(List<Movement> movements, Optional<UUID> next) {
    public MovementPage {
        movements = List.copyOf(movements);
    }

    /** Recibe uno más de los pedidos: si llegó, hay otra página. Así no hace falta contar toda la tabla. */
    public static MovementPage of(List<Movement> found, int size) {
        if (found.size() <= size) {
            return new MovementPage(found, Optional.empty());
        }
        var page = found.subList(0, size);
        return new MovementPage(page, Optional.of(page.getLast().id()));
    }
}
