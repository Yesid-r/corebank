package co.com.corebank360.r2dbc;

import static co.com.corebank360.r2dbc.TestBank.balanceOf;
import static co.com.corebank360.r2dbc.TestBank.openAccount;
import static co.com.corebank360.r2dbc.TestBank.owner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.r2dbc.TestBank.Holder;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import reactor.core.publisher.Mono;

/** Lo que la base de datos sostiene aunque el código Java se equivoque. */
@Timeout(60)
class DatabaseRulesTest {
    private static final TestBank BANK = new TestBank(Duration.ofSeconds(15));

    @AfterAll
    static void close() {
        BANK.pool.dispose();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE ledger_entry SET amount = 1",
            "DELETE FROM ledger_entry",
            "TRUNCATE ledger_entry CASCADE",
            "UPDATE journal_entry SET recorded_at = now()",
            "DELETE FROM journal_entry",
            "UPDATE transfer SET status = 'REJECTED'",
            "DROP TABLE ledger_entry",
            "SELECT * FROM flyway_schema_history"})
    void theApiUserCannotRewriteHistory(String sql) {
        var error = BANK.database.sql(sql).then().materialize().block().getThrowable();
        assertTrue(error.getCause().getMessage().matches(".*(permission denied|must be owner).*"), error::toString);
    }

    @Test
    void aBalanceCannotBeNegative() {
        Holder ana = openAccount("10");
        assertRejects("account_balance_balance_check",
                "UPDATE account_balance SET balance = -1 WHERE account_id = '" + ana.account().value() + "'");
    }

    @Test
    void anUnbalancedEntryFailsAtCommit() {
        assertRejects("desequilibrado", entryWithLines("('DEBIT', 50.00), ('CREDIT', 49.99)"));
    }

    @Test
    void anEntryWithoutLinesFailsAtCommit() {
        assertRejects("desequilibrado", """
                INSERT INTO journal_entry (journal_entry_id, type, effective_at, recorded_at)
                VALUES (gen_random_uuid(), 'ADJUSTMENT', now(), now())""");
    }

    @Test
    void aLineCannotBeAddedToAConfirmedEntry() {
        openAccount("10");
        assertRejects("desequilibrado", """
                INSERT INTO ledger_entry (journal_entry_id, ledger_account_id, side, amount)
                SELECT journal_entry_id, ledger_account_id, side, 1 FROM ledger_entry LIMIT 1""");
    }

    /** Dos transacciones toman las cuentas en orden contrario; PostgreSQL cancela una y se repite completa. */
    @Test
    void theUnitOfWorkRepeatsADeadlockedTransaction() {
        Holder ana = openAccount("100");
        Holder luis = openAccount("100");
        var accounts = new R2dbcAccountRepository(BANK.database);
        var unitOfWork = new ReactiveUnitOfWork(BANK.transaction, new SimpleMeterRegistry());
        var attempts = new AtomicInteger();

        Mono.when(creditSlowly(unitOfWork, accounts, attempts, ana.account(), luis.account()),
                creditSlowly(unitOfWork, accounts, attempts, luis.account(), ana.account())).block();

        assertTrue(attempts.get() > 2, "Se esperaba al menos un reintento");
        assertEquals(new BigDecimal("102.00"), balanceOf(ana));
        assertEquals(new BigDecimal("102.00"), balanceOf(luis));
    }

    private static Mono<Boolean> creditSlowly(ReactiveUnitOfWork unitOfWork, R2dbcAccountRepository accounts,
                                              AtomicInteger attempts, AccountId first, AccountId second) {
        return unitOfWork.execute(() -> {
            attempts.incrementAndGet();
            return accounts.credit(first, Money.cop("1"))
                    .then(Mono.delay(Duration.ofMillis(500)))
                    .then(accounts.credit(second, Money.cop("1")))
                    .thenReturn(true);
        });
    }

    private static void assertRejects(String reason, String sql) {
        var error = assertThrows(DataAccessException.class, () -> owner.execute(sql));
        assertTrue(error.getMessage().contains(reason), error::getMessage);
    }

    private static String entryWithLines(String lines) {
        return """
                WITH entry AS (
                    INSERT INTO journal_entry (journal_entry_id, type, effective_at, recorded_at)
                    VALUES (gen_random_uuid(), 'ADJUSTMENT', now(), now()) RETURNING journal_entry_id)
                INSERT INTO ledger_entry (journal_entry_id, ledger_account_id, side, amount)
                SELECT journal_entry_id, '00000000-0000-7000-8000-000000000001', l.side, l.amount
                FROM entry, (VALUES %s) AS l (side, amount)""".formatted(lines);
    }
}
