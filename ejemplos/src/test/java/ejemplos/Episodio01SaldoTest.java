package ejemplos;

import static ejemplos.Bd.ejecutar;
import static ejemplos.Bd.numero;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** El saldo no es un número: es el resultado de una historia. */
class Episodio01SaldoTest {

    @BeforeEach
    void tablas() throws SQLException {
        Bd.preparar("""
                DROP TABLE IF EXISTS cuenta, linea CASCADE;
                CREATE TABLE cuenta (id text PRIMARY KEY, saldo numeric NOT NULL);
                INSERT INTO cuenta VALUES ('ana', 100);

                CREATE TABLE linea (asiento int, cuenta text, lado text, importe numeric CHECK (importe > 0));
                CREATE OR REPLACE FUNCTION equilibrado() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF (SELECT sum(CASE lado WHEN 'DEBITO' THEN importe ELSE -importe END)
                        FROM linea WHERE asiento = NEW.asiento) <> 0 THEN
                        RAISE EXCEPTION 'El asiento % no cuadra', NEW.asiento;
                    END IF;
                    RETURN NULL;
                END $$;
                -- Se comprueba al confirmar, cuando ya están todas las líneas.
                CREATE CONSTRAINT TRIGGER cuadra AFTER INSERT ON linea
                    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION equilibrado();
                """);
    }

    @Test
    void junior_editaElSaldoYNadiePuedeExplicarlo() throws SQLException {
        try (var conexion = Bd.conectar()) {
            ejecutar(conexion, "UPDATE cuenta SET saldo = saldo + 50 WHERE id = 'ana'");
        }

        assertEquals(150, numero("SELECT saldo FROM cuenta WHERE id = 'ana'"));
        System.out.println("Junior: Ana tiene 150. ¿De dónde salieron los 50? No hay cómo saberlo.");
    }

    @Test
    void senior_guardaLaHistoriaYElSaldoSaleDeElla() throws SQLException {
        try (var conexion = Bd.transaccion()) {
            asiento(conexion, 1, "fondeo", "ana", "100", "100");
            asiento(conexion, 2, "luis", "ana", "50", "50");
            conexion.commit();
        }

        assertEquals(150, numero("""
                SELECT sum(CASE lado WHEN 'CREDITO' THEN importe ELSE -importe END) FROM linea WHERE cuenta = 'ana'"""));
        System.out.println("Senior: Ana tiene 150 = 100 de fondeo + 50 de Luis.");
    }

    @Test
    void senior_laBaseDeDatosRechazaDineroQueAparece() throws SQLException {
        try (var conexion = Bd.transaccion()) {
            asiento(conexion, 3, "luis", "ana", "49.99", "50.00");
            var error = assertThrows(SQLException.class, conexion::commit);
            System.out.println("Senior: sale 49.99 y entra 50.00 → " + error.getMessage().lines().findFirst().get());
        }
        assertEquals(0, numero("SELECT count(*) FROM linea"));
    }

    private static void asiento(java.sql.Connection conexion, int id, String sale, String entra, String debito,
                                String credito) throws SQLException {
        ejecutar(conexion, "INSERT INTO linea VALUES (?, ?, 'DEBITO', ?::numeric), (?, ?, 'CREDITO', ?::numeric)",
                id, sale, debito, id, entra, credito);
    }
}
