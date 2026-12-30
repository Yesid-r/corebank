package co.com.corebank360.model.reconciliation;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReconciliationReport(UUID id, Instant checkedAt, long accountsChecked, boolean ledgerBalanced,
                                   List<Difference> differences) {
    public ReconciliationReport {
        differences = List.copyOf(differences);
    }

    public boolean isClean() {
        return ledgerBalanced && differences.isEmpty();
    }
}
