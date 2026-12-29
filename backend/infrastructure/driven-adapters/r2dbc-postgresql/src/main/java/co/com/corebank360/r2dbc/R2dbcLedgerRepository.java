package co.com.corebank360.r2dbc;

import co.com.corebank360.model.ledger.JournalEntry;
import co.com.corebank360.model.ledger.LedgerAccountRef;
import co.com.corebank360.model.ledger.LedgerLine;
import co.com.corebank360.model.ledger.gateways.LedgerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.UuidV7;
import io.r2dbc.spi.Parameter;
import io.r2dbc.spi.Parameters;
import java.util.Currency;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class R2dbcLedgerRepository implements LedgerRepository {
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

    private Mono<Void> insertEntry(JournalEntry entry) {
        Parameter transfer = entry.transferId()
                .map(id -> (Parameter) Parameters.in(id.value()))
                .orElseGet(() -> Parameters.in(UUID.class));
        return database.sql("""
                        INSERT INTO journal_entry (journal_entry_id, type, transfer_id, effective_at, recorded_at)
                        SELECT :id, :type, :transfer, t.now, t.now
                        FROM (SELECT clock_timestamp() AS now) t
                        """)
                .bind("id", entry.id())
                .bind("type", entry.type().name())
                .bind("transfer", transfer)
                .then();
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
