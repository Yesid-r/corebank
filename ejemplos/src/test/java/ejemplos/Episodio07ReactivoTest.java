package ejemplos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

/** WebFlux no hará más rápida tu base de datos, y es fácil usarlo mal. */
class Episodio07ReactivoTest {
    private static final Duration CONSULTA = Duration.ofMillis(50);
    private final List<String> auditoria = Collections.synchronizedList(new ArrayList<>());

    Mono<Void> auditar(String hecho) {
        return Mono.fromRunnable(() -> auditoria.add(hecho));
    }

    Mono<String> transferirJunior() {
        return Mono.just("transferida").doOnNext(hecho -> auditar(hecho)); // Compila, y no hace nada.
    }

    Mono<String> transferirSenior() {
        return Mono.just("transferida").flatMap(hecho -> auditar(hecho).thenReturn(hecho));
    }

    @Test
    void junior_unMonoQueNadieEjecuta() {
        transferirJunior().block();

        assertEquals(List.of(), auditoria);
        System.out.println("Junior: la transferencia se hizo y la auditoría está vacía.");
    }

    @Test
    void senior_todoFormaParteDeLaCadena() {
        transferirSenior().block();

        assertEquals(List.of("transferida"), auditoria);
        System.out.println("Senior: auditoría = " + auditoria);
    }

    @Test
    void junior_bloqueaElHiloQueAtiendeATodos() {
        long tiempo = atenderVeinte(Mono.fromRunnable(() -> dormir(CONSULTA)));

        assertTrue(tiempo >= 1000, "tardó " + tiempo);
        System.out.println("Junior: 20 clientes, un hilo que espera de verdad: " + tiempo + " ms");
    }

    @Test
    void senior_elHiloSigueMientrasLaBaseResponde() {
        long tiempo = atenderVeinte(Mono.delay(CONSULTA).then());

        assertTrue(tiempo < 1000, "tardó " + tiempo);
        System.out.println("Senior: 20 clientes, el mismo hilo sin bloquear: " + tiempo
                + " ms. Cada consulta tarda lo mismo de siempre.");
    }

    private static long atenderVeinte(Mono<Void> consulta) {
        Scheduler unSoloHilo = Schedulers.newSingle("event-loop");
        try {
            long inicio = System.nanoTime();
            Flux.range(0, 20).flatMap(cliente -> consulta.subscribeOn(unSoloHilo)).blockLast();
            return Duration.ofNanos(System.nanoTime() - inicio).toMillis();
        } finally {
            unSoloHilo.dispose();
        }
    }

    private static void dormir(Duration tiempo) {
        try {
            Thread.sleep(tiempo);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
