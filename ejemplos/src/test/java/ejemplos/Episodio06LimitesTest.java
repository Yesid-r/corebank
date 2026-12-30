package ejemplos;

import static ejemplos.Bd.ejecutar;
import static ejemplos.Bd.numero;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** No, no necesitas microservicios: una transacción que se parte en dos. */
class Episodio06LimitesTest {
    private static final Runnable SE_CAE_LA_RED = () -> {
        throw new IllegalStateException("el servicio de Luis no responde");
    };

    @BeforeEach
    void cuentas() throws SQLException {
        Bd.preparar("""
                DROP TABLE IF EXISTS cuenta CASCADE;
                CREATE TABLE cuenta (id text PRIMARY KEY, saldo numeric NOT NULL);
                INSERT INTO cuenta VALUES ('ana', 100), ('luis', 100);
                """);
    }

    /** Un servicio por cuenta: cada uno confirma por su lado. */
    void transferirJunior(Runnable entreServicios) throws SQLException {
        try (var servicioDeAna = Bd.conectar()) {
            ejecutar(servicioDeAna, "UPDATE cuenta SET saldo = saldo - 30 WHERE id = 'ana'");
        }
        entreServicios.run();
        try (var servicioDeLuis = Bd.conectar()) {
            ejecutar(servicioDeLuis, "UPDATE cuenta SET saldo = saldo + 30 WHERE id = 'luis'");
        }
    }

    /** Módulos separados en el código, una sola transacción en la base de datos. */
    void transferirSenior(Runnable entreModulos) throws SQLException {
        try (var conexion = Bd.transaccion()) {
            ejecutar(conexion, "UPDATE cuenta SET saldo = saldo - 30 WHERE id = 'ana'");
            entreModulos.run();
            ejecutar(conexion, "UPDATE cuenta SET saldo = saldo + 30 WHERE id = 'luis'");
            conexion.commit();
        }
    }

    @Test
    void junior_laCaidaEntreServiciosBorraDinero() throws SQLException {
        assertThrows(IllegalStateException.class, () -> transferirJunior(SE_CAE_LA_RED));

        assertEquals(170, numero("SELECT sum(saldo) FROM cuenta"));
        System.out.println("Junior: había 200 en el banco y ahora hay 170.");
    }

    @Test
    void senior_oTodoONada() throws SQLException {
        assertThrows(IllegalStateException.class, () -> transferirSenior(SE_CAE_LA_RED));

        assertEquals(200, numero("SELECT sum(saldo) FROM cuenta"));
        System.out.println("Senior: la misma caída, y siguen los 200.");
    }
}
