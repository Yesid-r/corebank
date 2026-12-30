package co.com.corebank360.model.reconciliation;

import java.math.BigDecimal;
import java.util.List;

/** Lo que se encontró en una sola fotografía de la base de datos. */
public record Comparison(long accountsChecked, BigDecimal totalDebits, BigDecimal totalCredits,
                         List<Mismatch> mismatches) {
    public Comparison {
        mismatches = List.copyOf(mismatches);
    }
}
