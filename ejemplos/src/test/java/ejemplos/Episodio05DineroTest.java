package ejemplos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.junit.jupiter.api.Test;

/** Dinero sin errores de redondeo. */
class Episodio05DineroTest {

    record Dinero(BigDecimal importe) {
        Dinero {
            // UNNECESSARY lanza un error en vez de redondear: decidir qué centavo se pierde es del negocio.
            importe = importe.setScale(2, RoundingMode.UNNECESSARY);
        }

        static Dinero de(String importe) {
            return new Dinero(new BigDecimal(importe));
        }

        Dinero mas(Dinero otro) {
            return new Dinero(importe.add(otro.importe));
        }
    }

    @Test
    void junior_sumaUnMillonDeVecesDiezCentavos() {
        double total = 0;
        for (int i = 0; i < 1_000_000; i++) {
            total += 0.10;
        }

        assertNotEquals(100_000.00, total);
        System.out.println("Junior: un millón de cobros de 0.10 suman " + total);
    }

    @Test
    void senior_sumaExacto() {
        Dinero total = Dinero.de("0");
        for (int i = 0; i < 1_000_000; i++) {
            total = total.mas(Dinero.de("0.10"));
        }

        assertEquals(Dinero.de("100000"), total);
        System.out.println("Senior: un millón de cobros de 0.10 suman " + total.importe());
    }

    @Test
    void senior_noInventaNiPierdeUnCentavo() {
        assertThrows(ArithmeticException.class, () -> Dinero.de("33.333"));
        System.out.println("Senior: 33.333 se rechaza. Alguien debe decidir a quién le toca el centavo.");
    }
}
