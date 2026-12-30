package ejemplos;

import static ejemplos.Bd.ejecutar;
import static ejemplos.Bd.numero;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** El evento que nunca llegó: guardar en la base de datos y publicar son dos pasos, y algo se cae entre los dos. */
class Episodio08OutboxTest {
    private static final Runnable SE_CAE = () -> {
        throw new IllegalStateException("se fue la luz");
    };
    private static final Runnable TODO_BIEN = () -> { };

    /** Hace de RabbitMQ. */
    private final List<String> rabbit = new ArrayList<>();

    @BeforeEach
    void tablas() throws SQLException {
        Bd.preparar("""
                DROP TABLE IF EXISTS transferencia, outbox CASCADE;
                CREATE TABLE transferencia (id text PRIMARY KEY);
                CREATE TABLE outbox (evento text PRIMARY KEY, publicado boolean NOT NULL DEFAULT false);
                """);
    }

    void transferirJunior(Runnable justoDespuesDeGuardar) throws SQLException {
        try (var conexion = Bd.conectar()) {
            ejecutar(conexion, "INSERT INTO transferencia VALUES ('t-1')");
        }
        justoDespuesDeGuardar.run();
        rabbit.add("t-1");
    }

    void transferirSenior(Runnable justoDespuesDeGuardar) throws SQLException {
        try (var conexion = Bd.transaccion()) {
            ejecutar(conexion, "INSERT INTO transferencia VALUES ('t-1')");
            ejecutar(conexion, "INSERT INTO outbox (evento) VALUES ('t-1')");
            conexion.commit();
        }
        justoDespuesDeGuardar.run();
    }

    /** Un proceso aparte que se repite. Dos copias no toman el mismo evento. */
    void publicarPendientes(Runnable justoDespuesDePublicar) throws SQLException {
        try (var conexion = Bd.transaccion(); var consulta = conexion.createStatement()) {
            var pendientes = consulta.executeQuery(
                    "SELECT evento FROM outbox WHERE NOT publicado ORDER BY evento FOR UPDATE SKIP LOCKED");
            while (pendientes.next()) {
                rabbit.add(pendientes.getString(1));
                justoDespuesDePublicar.run();
                ejecutar(conexion, "UPDATE outbox SET publicado = true WHERE evento = ?", pendientes.getString(1));
            }
            conexion.commit();
        }
    }

    @Test
    void junior_laTransferenciaExisteYNadieSeEntera() throws SQLException {
        assertThrows(IllegalStateException.class, () -> transferirJunior(SE_CAE));

        assertEquals(1, numero("SELECT count(*) FROM transferencia"));
        assertEquals(List.of(), rabbit);
        System.out.println("Junior: 1 transferencia, 0 eventos. Y nada indica que falta uno.");
    }

    @Test
    void senior_elEventoEsperaEnLaBaseDeDatos() throws SQLException {
        assertThrows(IllegalStateException.class, () -> transferirSenior(SE_CAE));
        publicarPendientes(TODO_BIEN); // Al volver la luz.

        assertEquals(List.of("t-1"), rabbit);
        System.out.println("Senior: la misma caída, y el evento salió después.");
    }

    @Test
    void senior_puedeRepetirsePeroNoPerderse() throws SQLException {
        transferirSenior(TODO_BIEN);
        assertThrows(IllegalStateException.class, () -> publicarPendientes(SE_CAE));
        publicarPendientes(TODO_BIEN);

        assertEquals(List.of("t-1", "t-1"), rabbit);
        System.out.println("Senior: el evento llegó dos veces con el mismo id. Quien lo recibe debe ignorar el repetido.");
    }
}
