package ejemplos;

import static ejemplos.Bd.ejecutar;
import static ejemplos.Bd.numero;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pagaste dos veces por un timeout. */
class Episodio04IdempotenciaTest {

    @BeforeEach
    void cuentas() throws SQLException {
        Bd.preparar("""
                DROP TABLE IF EXISTS cuenta, solicitud CASCADE;
                CREATE TABLE cuenta (id text PRIMARY KEY, saldo numeric NOT NULL);
                INSERT INTO cuenta VALUES ('ana', 100);
                CREATE TABLE solicitud (clave text PRIMARY KEY, resultado text);
                """);
    }

    String pagarJunior(int importe) throws SQLException {
        try (var conexion = Bd.transaccion()) {
            ejecutar(conexion, "UPDATE cuenta SET saldo = saldo - ? WHERE id = 'ana'", importe);
            conexion.commit();
            return "pagado";
        }
    }

    String pagarSenior(String clave, int importe) throws SQLException {
        try (var conexion = Bd.transaccion()) {
            int nueva = ejecutar(conexion,
                    "INSERT INTO solicitud VALUES (?, 'pagado') ON CONFLICT DO NOTHING", clave);
            if (nueva == 1) {
                ejecutar(conexion, "UPDATE cuenta SET saldo = saldo - ? WHERE id = 'ana'", importe);
            }
            // La clave y el pago se confirman juntos: nunca queda una sin el otro.
            conexion.commit();
            return "pagado";
        }
    }

    @Test
    void junior_laRespuestaSePierdeYElClienteReintenta() throws SQLException {
        pagarJunior(30); // El pago se hizo, pero la respuesta nunca llegó al teléfono.
        pagarJunior(30);

        assertEquals(40, numero("SELECT saldo FROM cuenta"));
        System.out.println("Junior: una compra de 30 costó 60. Desactivar el botón no lo habría evitado.");
    }

    @Test
    void senior_elReintentoTraeLaMismaClave() throws SQLException {
        pagarSenior("compra-1", 30);
        pagarSenior("compra-1", 30);

        assertEquals(70, numero("SELECT saldo FROM cuenta"));
        System.out.println("Senior: dos solicitudes, una compra de 30.");
    }

    @Test
    void senior_dosVecesAlMismoTiempoTambien() throws Exception {
        var una = Bd.aLaVez(() -> pagarSenior("compra-2", 30));
        var otra = Bd.aLaVez(() -> pagarSenior("compra-2", 30));

        assertEquals(una.get(), otra.get());
        assertEquals(70, numero("SELECT saldo FROM cuenta"));
    }
}
