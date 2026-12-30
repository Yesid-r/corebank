package ejemplos;

import static ejemplos.Bd.numero;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * ¿Qué saldo tenías el martes? El miércoles el banco descubre que un depósito de 50 hecho el martes no se había
 * registrado, y lo registra con la fecha en que ocurrió.
 */
class Episodio10DosFechasTest {

    @BeforeEach
    void movimientos() throws SQLException {
        Bd.preparar("""
                DROP TABLE IF EXISTS movimiento CASCADE;
                CREATE TABLE movimiento (importe numeric, ocurrio date, registrado date);
                INSERT INTO movimiento VALUES
                    (100, '2026-12-28', '2026-12-28'), -- lunes
                    ( 50, '2026-12-29', '2026-12-30'); -- del martes, registrado el miércoles
                """);
    }

    long saldoJunior(String fecha) throws SQLException {
        return numero("SELECT sum(importe) FROM movimiento WHERE registrado <= ?::date", fecha);
    }

    long saldoSenior(String ocurridoHasta, String sabidoHasta) throws SQLException {
        return numero("SELECT sum(importe) FROM movimiento WHERE ocurrio <= ?::date AND registrado <= ?::date",
                ocurridoHasta, sabidoHasta);
    }

    @Test
    void junior_conUnaSolaFechaElDepositoDelMartesNoExiste() throws SQLException {
        assertEquals(100, saldoJunior("2026-12-29"));
        System.out.println("Junior: saldo del martes, 100. Los intereses de ese día saldrían mal.");
    }

    @Test
    void senior_respondeDosPreguntasDistintas() throws SQLException {
        assertEquals(150, saldoSenior("2026-12-29", "2026-12-30"));
        assertEquals(100, saldoSenior("2026-12-29", "2026-12-29"));
        System.out.println("Senior: el martes había 150. El martes el banco creía que había 100. Ambas son ciertas.");
    }
}
