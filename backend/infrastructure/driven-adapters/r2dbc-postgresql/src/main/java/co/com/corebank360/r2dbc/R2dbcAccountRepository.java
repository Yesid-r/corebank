package co.com.corebank360.r2dbc;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.AccountNumber;
import co.com.corebank360.model.account.AccountNumberTakenException;
import co.com.corebank360.model.account.AccountStatus;
import co.com.corebank360.model.account.AccountSummary;
import co.com.corebank360.model.account.AccountType;
import co.com.corebank360.model.account.Balance;
import co.com.corebank360.model.account.Recipient;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import io.r2dbc.spi.Readable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class R2dbcAccountRepository implements AccountRepository {
    private final DatabaseClient database;

    public R2dbcAccountRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<Account> findById(AccountId id) {
        return database.sql("""
                        SELECT account_id, customer_id, account_number, type, currency, status, created_at
                        FROM account
                        WHERE account_id = :id
                        """)
                .bind("id", id.value())
                .map(R2dbcAccountRepository::toAccount)
                .one();
    }

    @Override
    public Mono<Balance> balanceOf(AccountId id) {
        return database.sql("""
                        SELECT b.balance, a.currency, b.updated_at
                        FROM account_balance b
                        JOIN account a USING (account_id)
                        WHERE account_id = :id
                        """)
                .bind("id", id.value())
                .map(row -> new Balance(id, new Money(row.get("balance", BigDecimal.class),
                        Currency.getInstance(row.get("currency", String.class))), row.get("updated_at", Instant.class)))
                .one();
    }

    @Override
    public Flux<AccountSummary> findByCustomer(CustomerId customer) {
        return database.sql("""
                        SELECT a.account_id, a.customer_id, a.account_number, a.type, a.currency, a.status, a.created_at,
                               b.balance
                        FROM account a
                        JOIN account_balance b USING (account_id)
                        WHERE a.customer_id = :customer
                        ORDER BY a.account_id
                        """)
                .bind("customer", customer.value())
                .map(row -> {
                    Account account = toAccount(row);
                    return new AccountSummary(account,
                            new Money(row.get("balance", BigDecimal.class), account.currency()));
                })
                .all();
    }

    @Override
    public Mono<Recipient> findRecipient(AccountNumber number) {
        return database.sql("""
                        SELECT a.account_id, c.full_name
                        FROM account a
                        JOIN customer c USING (customer_id)
                        WHERE a.account_number = :number
                        """)
                .bind("number", number.value())
                .map(row -> Recipient.of(new AccountId(row.get("account_id", UUID.class)),
                        row.get("full_name", String.class)))
                .one();
    }

    @Override
    public Mono<Void> open(Account account) {
        return database.sql("""
                        INSERT INTO account (account_id, customer_id, account_number, type, currency, status, created_at)
                        VALUES (:id, :customer, :number, :type, :currency, :status, :createdAt)
                        """)
                .bind("id", account.id().value())
                .bind("customer", account.customerId().value())
                .bind("number", account.number().value())
                .bind("type", account.type().name())
                .bind("currency", account.currency().getCurrencyCode())
                .bind("status", account.status().name())
                .bind("createdAt", account.createdAt())
                .then()
                .onErrorMap(error -> PostgresErrors.isDuplicate(error, "account_account_number_key"),
                        error -> new AccountNumberTakenException())
                .then(database.sql("INSERT INTO account_balance (account_id) VALUES (:id)")
                        .bind("id", account.id().value())
                        .then());
    }

    // El orden lo decide PostgreSQL. Ordenar en Java sería un error: compara los UUID de otra forma.
    @Override
    public Flux<Account> lock(AccountId first, AccountId second) {
        return database.sql("""
                        SELECT a.account_id, a.customer_id, a.account_number, a.type, a.currency, a.status, a.created_at
                        FROM account a
                        JOIN account_balance b ON b.account_id = a.account_id
                        WHERE a.account_id IN (:first, :second)
                        ORDER BY a.account_id
                        FOR NO KEY UPDATE OF a, b
                        """)
                .bind("first", first.value())
                .bind("second", second.value())
                .map(R2dbcAccountRepository::toAccount)
                .all()
                .onErrorMap(PostgresErrors::isLockTimeout, error -> new BusinessException(ErrorCode.ACCOUNT_BUSY,
                        "La cuenta tiene demasiadas operaciones en curso", error));
    }

    @Override
    public Mono<Boolean> debitIfSufficient(AccountId id, Money amount) {
        return database.sql("""
                        UPDATE account_balance
                        SET balance = balance - :amount, version = version + 1, updated_at = clock_timestamp()
                        WHERE account_id = :id AND balance >= :amount
                        """)
                .bind("amount", amount.amount())
                .bind("id", id.value())
                .fetch().rowsUpdated()
                .map(rows -> rows == 1);
    }

    @Override
    public Mono<Void> credit(AccountId id, Money amount) {
        return database.sql("""
                        UPDATE account_balance
                        SET balance = balance + :amount, version = version + 1, updated_at = clock_timestamp()
                        WHERE account_id = :id
                        """)
                .bind("amount", amount.amount())
                .bind("id", id.value())
                .fetch().rowsUpdated()
                .flatMap(rows -> Rows.requireExactly(1, rows, "acreditar la cuenta"));
    }

    private static Account toAccount(Readable row) {
        return new Account(new AccountId(row.get("account_id", UUID.class)),
                new CustomerId(row.get("customer_id", UUID.class)),
                new AccountNumber(row.get("account_number", String.class)),
                AccountType.valueOf(row.get("type", String.class)),
                Currency.getInstance(row.get("currency", String.class)),
                AccountStatus.valueOf(row.get("status", String.class)),
                row.get("created_at", Instant.class));
    }
}
