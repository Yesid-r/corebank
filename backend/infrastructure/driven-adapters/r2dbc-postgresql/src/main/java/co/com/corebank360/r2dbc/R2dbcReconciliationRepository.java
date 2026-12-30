package co.com.corebank360.r2dbc;

import co.com.corebank360.model.reconciliation.Comparison;
import co.com.corebank360.model.reconciliation.Difference;
import co.com.corebank360.model.reconciliation.Mismatch;
import co.com.corebank360.model.reconciliation.gateways.ReconciliationRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.UuidV7;
import io.r2dbc.spi.Readable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
class R2dbcReconciliationRepository implements ReconciliationRepository {
    private final DatabaseClient database;

    R2dbcReconciliationRepository(DatabaseClient database) {
        this.database = database;
    }

    // Lee ambos lados en una sola instrucción, que en Read Committed ve una única fotografía. Recorre todo el ledger:
    // con muchos asientos conviene partir de un saldo ya conciliado en vez de sumar desde el inicio.
    @Override
    public Mono<Comparison> compare() {
        return database.sql("""
                        WITH ledger AS (
                            SELECT a.account_id,
                                   sum(l.amount) FILTER (WHERE l.side = 'DEBIT') AS debits,
                                   sum(l.amount) FILTER (WHERE l.side = 'CREDIT') AS credits
                            FROM ledger_account a JOIN ledger_entry l USING (ledger_account_id)
                            GROUP BY a.account_id
                        ), compared AS (
                            SELECT b.account_id, b.balance AS operational,
                                   coalesce(l.credits, 0) - coalesce(l.debits, 0) AS ledger
                            FROM account_balance b LEFT JOIN ledger l USING (account_id)
                        ), summary AS (
                            SELECT (SELECT count(*) FROM compared) AS accounts,
                                   coalesce(sum(debits), 0) AS debits, coalesce(sum(credits), 0) AS credits
                            FROM ledger
                        )
                        SELECT s.accounts, s.debits, s.credits, c.account_id, c.operational, c.ledger
                        FROM summary s LEFT JOIN compared c ON c.operational <> c.ledger
                        ORDER BY c.account_id
                        """)
                .map(Row::from)
                .all()
                .collectList()
                .map(rows -> new Comparison(rows.getFirst().accounts(), rows.getFirst().debits(),
                        rows.getFirst().credits(), rows.stream().map(Row::mismatch).flatMap(Optional::stream).toList()));
    }

    @Override
    public Mono<Void> saveRun(UUID run, Instant checkedAt, Comparison comparison) {
        return database.sql("""
                        INSERT INTO reconciliation_run (run_id, checked_at, accounts_checked, total_debits, total_credits)
                        VALUES (:run, :checkedAt, :accounts, :debits, :credits)
                        """)
                .bind("run", run)
                .bind("checkedAt", checkedAt)
                .bind("accounts", comparison.accountsChecked())
                .bind("debits", comparison.totalDebits())
                .bind("credits", comparison.totalCredits())
                .then();
    }

    @Override
    public Mono<Difference> open(UUID run, Mismatch mismatch) {
        return database.sql("""
                        INSERT INTO reconciliation_difference (difference_id, account_id, operational_balance,
                                                               ledger_balance, first_run_id, last_run_id)
                        VALUES (:id, :account, :operational, :ledger, :run, :run)
                        ON CONFLICT (account_id) WHERE status = 'OPEN' DO UPDATE
                        SET operational_balance = excluded.operational_balance,
                            ledger_balance = excluded.ledger_balance, last_run_id = excluded.last_run_id
                        RETURNING difference_id
                        """)
                .bind("id", UuidV7.next())
                .bind("account", mismatch.account().value())
                .bind("operational", mismatch.operational())
                .bind("ledger", mismatch.ledger())
                .bind("run", run)
                .map(row -> new Difference(row.get("difference_id", UUID.class), mismatch))
                .one();
    }

    @Override
    public Flux<Difference> findOpen() {
        return database.sql("""
                        SELECT difference_id, account_id, operational_balance, ledger_balance
                        FROM reconciliation_difference
                        WHERE status = 'OPEN'
                        ORDER BY difference_id
                        """)
                .map(row -> new Difference(row.get("difference_id", UUID.class),
                        new Mismatch(new AccountId(row.get("account_id", UUID.class)),
                                row.get("operational_balance", BigDecimal.class),
                                row.get("ledger_balance", BigDecimal.class))))
                .all();
    }

    @Override
    public Mono<Boolean> review(UUID difference, String note, String reviewedBy, Instant reviewedAt) {
        return database.sql("""
                        UPDATE reconciliation_difference
                        SET status = 'REVIEWED', review_note = :note, reviewed_by = :reviewedBy, reviewed_at = :reviewedAt
                        WHERE difference_id = :id AND status = 'OPEN'
                        """)
                .bind("note", note)
                .bind("reviewedBy", reviewedBy)
                .bind("reviewedAt", reviewedAt)
                .bind("id", difference)
                .fetch().rowsUpdated()
                .map(rows -> rows == 1);
    }

    private record Row(long accounts, BigDecimal debits, BigDecimal credits, Optional<Mismatch> mismatch) {
        static Row from(Readable row) {
            return new Row(row.get("accounts", Long.class), row.get("debits", BigDecimal.class),
                    row.get("credits", BigDecimal.class),
                    Optional.ofNullable(row.get("account_id", UUID.class)).map(account -> new Mismatch(
                            new AccountId(account), row.get("operational", BigDecimal.class),
                            row.get("ledger", BigDecimal.class).setScale(2))));
        }
    }
}
