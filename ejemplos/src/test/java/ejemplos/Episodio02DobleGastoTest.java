package ejemplos;

import static ejemplos.Bd.ejecutar;
import static ejemplos.Bd.numero;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.util.concurrent.CyclicBarrier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cómo gastar 160 teniendo 100. */
class Episodio02DobleGastoTest {
    /** Hace que ambos lean antes de que alguno escriba. En producción basta con mala suerte. */
    private final CyclicBarrier ambosLeyeron = new CyclicBarrier(2);

    @BeforeEach
    void cuenta() throws SQLException {
        Bd.preparar("""
                DROP TABLE IF EXISTS cuenta CASCADE;
                CREATE TABLE cuenta (id text PRIMARY KEY, saldo numeric NOT NULL);
                INSERT INTO cuenta VALUES ('ana', 100);
                """);
    }

    boolean retirarJunior(int importe) throws Exception {
        try (var conexion = Bd.transaccion()) {
            long saldo = numero(conexion, "SELECT saldo FROM cuenta WHERE id = 'ana'");
            ambosLeyeron.await();
            if (saldo < importe) {
                return false;
            }
            ejecutar(conexion, "UPDATE cuenta SET saldo = ? WHERE id = 'ana'", saldo - importe);
            conexion.commit();
            return true;
        }
    }

    boolean retirarSenior(int importe) throws Exception {
        try (var conexion = Bd.transaccion()) {
            ambosLeyeron.await();
            int filas = ejecutar(conexion,
                    "UPDATE cuenta SET saldo = saldo - ? WHERE id = 'ana' AND saldo >= ?", importe, importe);
            conexion.commit();
            return filas == 1;
        }
    }

    @Test
    void junior_dosRetirosDe80ConSaldoDe100() throws Exception {
        var uno = Bd.aLaVez(() -> retirarJunior(80));
        var otro = Bd.aLaVez(() -> retirarJunior(80));

        assertTrue(uno.get() && otro.get());
        assertEquals(20, numero("SELECT saldo FROM cuenta"));
        System.out.println("Junior: se entregaron 160 y el saldo dice 20. El banco perdió 60.");
    }

    @Test
    void senior_laCondicionYLaEscrituraVanJuntas() throws Exception {
        var uno = Bd.aLaVez(() -> retirarSenior(80));
        var otro = Bd.aLaVez(() -> retirarSenior(80));

        assertTrue(uno.get() ^ otro.get());
        assertEquals(20, numero("SELECT saldo FROM cuenta"));
        System.out.println("Senior: un retiro pasa, el otro cambia 0 filas. Se entregaron 80.");
    }
}
