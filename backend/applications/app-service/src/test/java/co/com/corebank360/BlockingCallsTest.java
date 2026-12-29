package co.com.corebank360;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import reactor.blockhound.BlockingOperationError;
import reactor.netty.resources.LoopResources;

/** Comprueba al vigilante: si BlockHound dejara de estar activo, las demás pruebas de la API pasarían igual. */
class BlockingCallsTest {

    @Test
    void blockingAThreadThatAttendsRequestsIsDetected() {
        LoopResources threads = LoopResources.create("peticiones", 1, true);
        Callable<Boolean> slowWork = () -> {
            Thread.sleep(1);
            return true;
        };
        try {
            var attempt = threads.onServer(false).next().submit(slowWork);
            var error = assertThrows(ExecutionException.class, () -> attempt.get(5, TimeUnit.SECONDS));
            assertInstanceOf(BlockingOperationError.class, error.getCause());
        } finally {
            threads.dispose();
        }
    }
}
