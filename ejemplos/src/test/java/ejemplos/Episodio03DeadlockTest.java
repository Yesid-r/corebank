package ejemplos;

import static ejemplos.Bd.ejecutar;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.SQLException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** El abrazo mortal: Ana le envía a Luis mientras Luis le envía a Ana. */
class Episodio03DeadlockTest {
    private final CyclicBarrier cadaUnoTieneUna = new CyclicBarrier(2);

    @BeforeEach
    void cuentas() throws SQLException {
        Bd.preparar("""
                DROP TABLE IF EXISTS cuenta CASCADE;
                CREATE TABLE cuenta (id text PRIMARY KEY, saldo numeric NOT NULL);
                INSERT INTO cuenta VALUES ('ana', 100), ('luis', 100);
                """);
    }

    Void transferirJunior(String origen, String destino) throws Exception {
        try (var conexion = Bd.transaccion()) {
            ejecutar(conexion, "UPDATE cuenta SET saldo = saldo - 10 WHERE id = ?", origen);
            cadaUnoTieneUna.await(5, TimeUnit.SECONDS);
            ejecutar(conexion, "UPDATE cuenta SET saldo = saldo + 10 WHERE id = ?", destino);
            conexion.commit();
            return null;
        }
    }

    Void transferirSenior(String origen, String destino) throws Exception {
        try (var conexion = Bd.transaccion(); var bloqueo = conexion.prepareStatement(
                "SELECT id FROM cuenta WHERE id IN (?, ?) ORDER BY id FOR NO KEY UPDATE")) {
            bloqueo.setString(1, origen);
            bloqueo.setString(2, destino);
            bloqueo.executeQuery();
            ejecutar(conexion, "UPDATE cuenta SET saldo = saldo - 10 WHERE id = ?", origen);
            ejecutar(conexion, "UPDATE cuenta SET saldo = saldo + 10 WHERE id = ?", destino);
            conexion.commit();
            return null;
        }
    }

    @Test
    void junior_cadaUnoEsperaLoQueElOtroTiene() throws Exception {
        var ida = Bd.aLaVez(() -> transferirJunior("ana", "luis"));
        var vuelta = Bd.aLaVez(() -> transferirJunior("luis", "ana"));

        var errores = Stream.of(Bd.errorDe(ida), Bd.errorDe(vuelta)).filter(java.util.Objects::nonNull).toList();
        assertEquals(1, errores.size());
        assertEquals("40P01", errores.getFirst().getSQLState());
        System.out.println("Junior: PostgreSQL canceló una de las dos → "
                + errores.getFirst().getMessage().lines().findFirst().get());
    }

    @Test
    void senior_todosBloqueanEnElMismoOrden() throws Exception {
        for (int i = 0; i < 200; i++) {
            var ida = Bd.aLaVez(() -> transferirSenior("ana", "luis"));
            var vuelta = Bd.aLaVez(() -> transferirSenior("luis", "ana"));
            assertNull(Bd.errorDe(ida));
            assertNull(Bd.errorDe(vuelta));
        }
        System.out.println("Senior: 400 transferencias cruzadas, ningún deadlock.");
    }
}
