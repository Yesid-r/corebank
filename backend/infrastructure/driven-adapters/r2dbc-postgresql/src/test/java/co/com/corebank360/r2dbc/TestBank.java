package co.com.corebank360.r2dbc;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import co.com.corebank360.r2dbc.config.PostgreSQLConnectionPool;
import co.com.corebank360.r2dbc.config.PostgresqlConnectionProperties;
import co.com.corebank360.usecase.transfer.ExecuteTransferUseCase;
import co.com.corebank360.usecase.transfer.TransferCommand;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.UuidV7;
import co.com.corebank360.model.transfer.TransferOrder;
import io.r2dbc.pool.ConnectionPool;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Un PostgreSQL real con las migraciones reales. La aplicación entra con su usuario limitado;
 * {@link #owner} es el dueño del esquema y solo prepara y revisa datos.
 */
final class TestBank {
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final AtomicLong SEQUENCE = new AtomicLong(1_000_000_000L);
    static final JdbcTemplate owner;

    static {
        POSTGRES.start();
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source)
                .locations("filesystem:" + System.getProperty("corebank.migrations"))
                .load().migrate();
        owner = new JdbcTemplate(source);
        owner.execute("CREATE USER corebank_api PASSWORD 'solo-pruebas' IN ROLE corebank_api_role");
    }

    final ConnectionPool pool;
    final DatabaseClient database;
    final TransactionalOperator transaction;

    TestBank(Duration lockTimeout) {
        var properties = new PostgresqlConnectionProperties(POSTGRES.getHost(), POSTGRES.getMappedPort(5432),
                POSTGRES.getDatabaseName(), "public", "corebank_api", "solo-pruebas", 15, Duration.ofSeconds(20),
                lockTimeout);
        pool = new PostgreSQLConnectionPool().connectionPool(properties);
        database = DatabaseClient.create(pool);
        transaction = TransactionalOperator.create(new R2dbcTransactionManager(pool));
    }

    Repositories repositories() {
        return new Repositories(new R2dbcAccountRepository(database), new R2dbcIdempotencyRepository(database),
                new R2dbcTransferRepository(database), new R2dbcLedgerRepository(database),
                new R2dbcOutboxRepository(database));
    }

    ExecuteTransferUseCase executeTransfer() {
        return executeTransfer(repositories());
    }

    ExecuteTransferUseCase executeTransfer(Repositories r) {
        return executeTransfer(r, Clock.systemUTC());
    }

    ExecuteTransferUseCase executeTransfer(Repositories r, Clock clock) {
        return new ExecuteTransferUseCase(new ReactiveUnitOfWork(transaction, new SimpleMeterRegistry()), new R2dbcCustomerRepository(database),
                r.accounts(), r.idempotency(), r.transfers(), r.ledger(), r.outbox(), clock);
    }

    /** Abre una cuenta ficticia. El dinero inicial entra con un asiento, como exige RN-11. */
    static Holder openAccount(String balance) {
        long number = SEQUENCE.incrementAndGet();
        UUID customer = UuidV7.next();
        AccountId account = AccountId.next();
        String subject = "sub-" + number;
        owner.update("INSERT INTO customer VALUES (?, ?, 'CC', ?, 'Persona Ficticia', 'ficticia@example.com', 'ACTIVE')",
                customer, subject, String.valueOf(number));
        owner.update("INSERT INTO account VALUES (?, ?, ?, 'SAVINGS', 'COP', 'ACTIVE')",
                account.value(), customer, String.valueOf(number));
        owner.update("INSERT INTO account_balance (account_id, balance) VALUES (?, ?)",
                account.value(), new BigDecimal(balance));
        owner.update("INSERT INTO ledger_account VALUES (?, 'CUSTOMER_DEPOSIT', 'CREDIT', ?, 'COP')",
                UuidV7.next(), account.value());
        if (new BigDecimal(balance).signum() > 0) {
            owner.update("""
                    WITH entry AS (
                        INSERT INTO journal_entry (journal_entry_id, type, effective_at, recorded_at)
                        SELECT ?, 'OPENING', now(), now() RETURNING journal_entry_id)
                    INSERT INTO ledger_entry (journal_entry_id, ledger_account_id, side, amount)
                    SELECT journal_entry_id, ledger_account_id, normal_side, ?
                    FROM entry, ledger_account WHERE kind = 'FUNDING' OR account_id = ?
                    """, UuidV7.next(), new BigDecimal(balance), account.value());
        }
        return new Holder(subject, account);
    }

    static BigDecimal balanceOf(Holder holder) {
        return owner.queryForObject("SELECT balance FROM account_balance WHERE account_id = ?", BigDecimal.class,
                holder.account().value());
    }

    static BigDecimal ledgerBalanceOf(Holder holder) {
        return owner.queryForObject("""
                SELECT coalesce(sum(CASE l.side WHEN 'CREDIT' THEN l.amount ELSE -l.amount END), 0)
                FROM ledger_entry l JOIN ledger_account a USING (ledger_account_id) WHERE a.account_id = ?
                """, BigDecimal.class, holder.account().value());
    }

    static int count(String sql, Object... args) {
        return owner.queryForObject("SELECT count(*) FROM " + sql, Integer.class, args);
    }

    record Holder(String subject, AccountId account) {
        TransferCommand sends(String amount, Holder to, String key) {
            return new TransferCommand(subject, new IdempotencyKey(key),
                    new TransferOrder(account, to.account, Money.cop(amount)));
        }
    }

    record Repositories(R2dbcAccountRepository accounts, R2dbcIdempotencyRepository idempotency,
                        R2dbcTransferRepository transfers, R2dbcLedgerRepository ledger,
                        R2dbcOutboxRepository outbox) {
    }
}
