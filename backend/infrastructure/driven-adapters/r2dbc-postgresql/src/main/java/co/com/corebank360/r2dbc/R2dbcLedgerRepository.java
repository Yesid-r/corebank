package co.com.corebank360.r2dbc;

import co.com.corebank360.model.ledger.EntrySide;
import co.com.corebank360.model.ledger.HistoricalBalance;
import co.com.corebank360.model.ledger.JournalEntry;
import co.com.corebank360.model.ledger.JournalEntryType;
import co.com.corebank360.model.ledger.LedgerAccountRef;
import co.com.corebank360.model.ledger.LedgerLine;
import co.com.corebank360.model.ledger.Movement;
import co.com.corebank360.model.ledger.RecordedEntry;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import io.r2dbc.spi.Parameter;
import io.r2dbc.spi.Parameters;
import io.r2dbc.spi.Readable;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class R2dbcLedgerRepository implements LedgerRepository {
    // El reloj de un servidor puede retroceder al corregirse. Quien escribe tiene bloqueadas sus cuentas, así que basta
    // con no quedar antes de su último asiento para que las fechas sigan el orden real.
    private static final String LEDGER_TIME = """
            SELECT GREATEST(clock_timestamp(), max(last.recorded_at)) AS now
            FROM ledger_account a
            CROSS JOIN LATERAL (
                SELECT j.recorded_at
                FROM ledger_entry l JOIN journal_entry j USING (journal_entry_id)
                WHERE l.ledger_account_id = a.ledger_account_id
                ORDER BY l.ledger_entry_id DESC LIMIT 1) last
            WHERE a.account_id = ANY(:accounts)
            """;

    private final DatabaseClient database;

    public R2dbcLedgerRepository(DatabaseClient database) {
        this.database = database;
    }

    @Override
    public Mono<Void> openDeposit(AccountId account, Currency currency) {
        return database.sql("""
                        INSERT INTO ledger_account (ledger_account_id, kind, normal_side, account_id, currency)
                        VALUES (:id, 'CUSTOMER_DEPOSIT', 'CREDIT', :account, :currency)
                        """)
                .bind("id", UuidV7.next())
                .bind("account", account.value())
                .bind("currency", currency.getCurrencyCode())
                .then();
    }

    // concatMap conserva el orden y usa la conexión de la transacción para una línea a la vez.
    @Override
    public Mono<Void> append(JournalEntry entry) {
        return insertEntry(entry)
                .thenMany(Flux.fromIterable(entry.lines()).concatMap(line -> insertLine(entry.id(), line)))
                .then();
    }

    /**
     * Pagina por el identificador de la línea, no por la fecha. En una misma cuenta ese orden es el de confirmación:
     * quien escribe tiene la cuenta bloqueada (ADR-002), así que nunca aparece después una línea con un número menor.
     * La cuenta se busca en una subconsulta: con un JOIN, PostgreSQL leía y ordenaba toda la historia para dar una página.
     */
    @Override
    public Flux<Movement> movements(AccountId account, Optional<UUID> after, int limit) {
        return after.map(movement -> lineOf(account, movement)).orElseGet(() -> Mono.just(Long.MAX_VALUE))
                .flatMapMany(position -> database.sql("""
                                SELECT j.journal_entry_id, j.type, l.side, l.amount, a.currency, j.transfer_id,
                                       j.effective_at, j.recorded_at
                                FROM ledger_entry l
                                JOIN ledger_account a USING (ledger_account_id)
                                JOIN journal_entry j USING (journal_entry_id)
                                WHERE l.ledger_account_id = (SELECT ledger_account_id FROM ledger_account
                                                             WHERE account_id = :account)
                                    AND l.ledger_entry_id < :position
                                ORDER BY l.ledger_entry_id DESC
                                LIMIT :limit
                                """)
                        .bind("account", account.value())
                        .bind("position", position)
                        .bind("limit", limit)
                        .map(R2dbcLedgerRepository::toMovement)
                        .all());
    }

    @Override
    public Mono<RecordedEntry> entryOf(TransferId transfer) {
        return database.sql("SELECT journal_entry_id, effective_at FROM journal_entry WHERE transfer_id = :transfer")
                .bind("transfer", transfer.value())
                .map(row -> new RecordedEntry(row.get("journal_entry_id", UUID.class),
                        row.get("effective_at", Instant.class)))
                .one();
    }

    @Override
    public Mono<Instant> now(AccountId... accounts) {
        return database.sql(LEDGER_TIME)
                .bind("accounts", Stream.of(accounts).map(AccountId::value).toArray(UUID[]::new))
                .map(row -> row.get("now", Instant.class))
                .one();
    }

    // El signo sale del lado normal de la cuenta: para un depósito, el crédito suma y el débito resta.
    @Override
    public Mono<HistoricalBalance> balanceAt(AccountId account, Optional<Instant> effectiveAt,
                                             Optional<Instant> knownAt) {
        return database.sql("""
                        SELECT a.currency, coalesce(sum(CASE l.side WHEN a.normal_side THEN l.amount
                                                                    ELSE -l.amount END), 0) AS balance
                        FROM ledger_account a
                        LEFT JOIN (ledger_entry l JOIN journal_entry j USING (journal_entry_id))
                            ON l.ledger_account_id = a.ledger_account_id
                            AND j.effective_at <= coalesce(:effectiveAt, 'infinity')
                            AND j.recorded_at <= coalesce(:knownAt, 'infinity')
                        WHERE a.account_id = :account
                        GROUP BY a.currency
                        """)
                .bind("account", account.value())
                .bind("effectiveAt", nullable(effectiveAt))
                .bind("knownAt", nullable(knownAt))
                .map(row -> new HistoricalBalance(row.get("balance", BigDecimal.class).setScale(2),
                        Currency.getInstance(row.get("currency", String.class))))
                .one();
    }

    private static Parameter nullable(Optional<Instant> date) {
        return date.map(value -> (Parameter) Parameters.in(value.atOffset(ZoneOffset.UTC)))
                .orElseGet(() -> Parameters.in(OffsetDateTime.class));
    }

    private Mono<Long> lineOf(AccountId account, UUID movement) {
        return database.sql("""
                        SELECT l.ledger_entry_id
                        FROM ledger_entry l
                        JOIN ledger_account a USING (ledger_account_id)
                        WHERE l.journal_entry_id = :movement AND a.account_id = :account
                        """)
                .bind("movement", movement)
                .bind("account", account.value())
                .map(row -> row.get("ledger_entry_id", Long.class))
                .one()
                .switchIfEmpty(Mono.error(() -> new BusinessException(ErrorCode.INVALID_QUERY,
                        "El cursor no corresponde a esta cuenta")));
    }

    private static Movement toMovement(Readable row) {
        return new Movement(row.get("journal_entry_id", UUID.class),
                JournalEntryType.valueOf(row.get("type", String.class)),
                EntrySide.valueOf(row.get("side", String.class)),
                new Money(row.get("amount", BigDecimal.class), Currency.getInstance(row.get("currency", String.class))),
                Optional.ofNullable(row.get("transfer_id", UUID.class)).map(TransferId::new),
                row.get("effective_at", Instant.class), row.get("recorded_at", Instant.class));
    }

    private Mono<Void> insertEntry(JournalEntry entry) {
        Parameter transfer = entry.transferId()
                .map(id -> (Parameter) Parameters.in(id.value()))
                .orElseGet(() -> Parameters.in(UUID.class));
        return database.sql("""
                        INSERT INTO journal_entry (journal_entry_id, type, transfer_id, reverses_entry_id, effective_at,
                                                   recorded_at)
                        SELECT :id, :type, :transfer, :reverses, LEAST(:effectiveAt, t.now), t.now
                        FROM (""" + LEDGER_TIME + ") t")
                .bind("accounts", customerAccounts(entry))
                .bind("id", entry.id())
                .bind("type", entry.type().name())
                .bind("transfer", transfer)
                .bind("reverses", entry.reverses().map(id -> (Parameter) Parameters.in(id))
                        .orElseGet(() -> Parameters.in(UUID.class)))
                .bind("effectiveAt", nullable(entry.effectiveAt()))
                .then();
    }

    private static UUID[] customerAccounts(JournalEntry entry) {
        return entry.lines().stream()
                .map(LedgerLine::account)
                .filter(LedgerAccountRef.CustomerDeposit.class::isInstance)
                .map(account -> ((LedgerAccountRef.CustomerDeposit) account).accountId().value())
                .toArray(UUID[]::new);
    }

    private Mono<Void> insertLine(UUID entryId, LedgerLine line) {
        var insert = switch (line.account()) {
            case LedgerAccountRef.CustomerDeposit deposit -> database.sql("""
                            INSERT INTO ledger_entry (journal_entry_id, ledger_account_id, side, amount)
                            SELECT :entry, ledger_account_id, :side, :amount
                            FROM ledger_account
                            WHERE account_id = :account AND currency = :currency
                            """)
                    .bind("account", deposit.accountId().value());
            case LedgerAccountRef.Funding _ -> database.sql("""
                    INSERT INTO ledger_entry (journal_entry_id, ledger_account_id, side, amount)
                    SELECT :entry, ledger_account_id, :side, :amount
                    FROM ledger_account
                    WHERE kind = 'FUNDING' AND currency = :currency
                    """);
        };
        return insert.bind("entry", entryId)
                .bind("side", line.side().name())
                .bind("amount", line.amount().amount())
                .bind("currency", line.amount().currency().getCurrencyCode())
                .fetch().rowsUpdated()
                .flatMap(rows -> Rows.requireExactly(1, rows, "registrar una línea del asiento"));
    }
}
