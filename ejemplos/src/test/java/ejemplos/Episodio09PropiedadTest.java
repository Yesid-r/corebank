package ejemplos;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Cambié un id y vi tu cuenta. */
class Episodio09PropiedadTest {
    record Cuenta(String titular, int saldo) {
    }

    record Respuesta(int estado, Integer saldo) {
        static final Respuesta NO_EXISTE = new Respuesta(404, null);
    }

    private final Map<String, Cuenta> cuentas = Map.of("c-1", new Cuenta("ana", 100), "c-2", new Cuenta("luis", 900));

    Respuesta saldoJunior(Optional<String> sesion, String cuenta) {
        if (sesion.isEmpty()) {
            return new Respuesta(401, null);
        }
        return new Respuesta(200, cuentas.get(cuenta).saldo());
    }

    Respuesta saldoSenior(Optional<String> sesion, String cuenta) {
        if (sesion.isEmpty()) {
            return new Respuesta(401, null);
        }
        return Optional.ofNullable(cuentas.get(cuenta))
                .filter(encontrada -> encontrada.titular().equals(sesion.get()))
                .map(propia -> new Respuesta(200, propia.saldo()))
                .orElse(Respuesta.NO_EXISTE);
    }

    @Test
    void junior_compruebaQueHayaSesionYNadaMas() {
        assertEquals(new Respuesta(200, 900), saldoJunior(Optional.of("ana"), "c-2"));
        System.out.println("Junior: Ana cambió c-1 por c-2 en la dirección y vio los 900 de Luis.");
    }

    @Test
    void senior_compruebaDeQuienEsLaCuenta() {
        assertEquals(new Respuesta(200, 100), saldoSenior(Optional.of("ana"), "c-1"));
        assertEquals(Respuesta.NO_EXISTE, saldoSenior(Optional.of("ana"), "c-2"));
    }

    @Test
    void senior_noRevelaQueCuentasExisten() {
        assertEquals(saldoSenior(Optional.of("ana"), "no-existe"), saldoSenior(Optional.of("ana"), "c-2"));
        System.out.println("Senior: la cuenta ajena y la inexistente responden igual, 404.");
    }
}
