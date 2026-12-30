package co.com.corebank360.r2dbc;

import static co.com.corebank360.r2dbc.TestBank.count;
import static co.com.corebank360.r2dbc.TestBank.openAccount;
import static co.com.corebank360.r2dbc.TestBank.owner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.com.corebank360.model.ledger.JournalEntryType;
import co.com.corebank360.model.ledger.Movement;
import co.com.corebank360.model.ledger.MovementPage;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.r2dbc.TestBank.Holder;
import co.com.corebank360.usecase.account.FindRecipientUseCase;
import co.com.corebank360.usecase.account.GetBalanceUseCase;
import co.com.corebank360.usecase.account.ListAccountsUseCase;
import co.com.corebank360.usecase.ledger.ListMovementsUseCase;
import co.com.corebank360.usecase.transfer.ExecuteTransferUseCase;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

@Timeout(60)
class StatementIntegrationTest {
    private static final TestBank BANK = new TestBank(Duration.ofSeconds(15));

    private final R2dbcAccountRepository accounts = new R2dbcAccountRepository(BANK.database);
    private final R2dbcCustomerRepository customers = new R2dbcCustomerRepository(BANK.database);
    private final ExecuteTransferUseCase transfers = BANK.executeTransfer();
    private final ListMovementsUseCase listMovements =
            new ListMovementsUseCase(customers, accounts, new R2dbcLedgerRepository(BANK.database));

    @AfterAll
    static void close() {
        BANK.pool.dispose();
    }

    @Test
    void showsTheMovementsAsTheOwnerSeesThem() {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        var transfer = transfers.execute(ana.sends("80", luis, "extracto-01")).block();

        List<Movement> movements = page(ana, Optional.empty(), 10).movements();

        assertEquals(List.of(JournalEntryType.TRANSFER, JournalEntryType.OPENING),
                movements.stream().map(Movement::type).toList());
        assertFalse(movements.getFirst().isIncoming());
        assertEquals(Money.cop("80"), movements.getFirst().amount());
        assertEquals(Optional.of(transfer.id()), movements.getFirst().transferId());
        assertTrue(movements.getLast().isIncoming());
        assertTrue(page(luis, Optional.empty(), 10).movements().getFirst().isIncoming());
        assertEquals(Money.cop("20"),
                new GetBalanceUseCase(customers, accounts).get(ana.subject(), ana.account()).block().available());
    }

    @Test
    void listsTheOwnAccountsAndFindsARecipientByNumber() {
        Holder ana = openAccount("100.00");
        openAccount("50.00");

        var own = new ListAccountsUseCase(customers, accounts).list(ana.subject()).collectList().block();

        assertEquals(List.of(ana.account()), own.stream().map(summary -> summary.account().id()).toList());
        assertEquals(Money.cop("100"), own.getFirst().available());
        var number = own.getFirst().account().number().value();
        assertEquals(ana.account(), new FindRecipientUseCase(accounts).find(number).block().account());
    }

    /** Mientras alguien lee página por página, llegan 60 movimientos más. Los 40 que ya estaban salen una sola vez. */
    @Test
    void newMovementsNeitherRepeatNorHideTheOldOnes() {
        Holder ana = openAccount("1000.00");
        Holder luis = openAccount("1000.00");
        send(ana, luis, "antes", 39).blockLast();
        List<UUID> before = entriesOf(ana);
        var arriving = send(luis, ana, "durante", 60).subscribeOn(Schedulers.parallel())
                .collectList().toFuture();

        List<UUID> read = new ArrayList<>();
        Optional<UUID> cursor = Optional.empty();
        do {
            MovementPage page = page(ana, cursor, 3);
            page.movements().forEach(movement -> read.add(movement.id()));
            cursor = page.next();
        } while (cursor.isPresent());
        arriving.join();

        assertEquals(40, before.size());
        assertEquals(read.size(), new HashSet<>(read).size());
        assertEquals(before, read.subList(read.size() - 40, read.size()));
        assertEquals(100, entriesOf(ana).size());
    }

    /** La base de la paginación: en una cuenta, un número mayor siempre se registró después. */
    @Test
    void withinAnAccountTheLineNumberFollowsTheOrderOfRegistration() {
        Holder ana = openAccount("1000.00");
        List<Holder> others = List.of(openAccount("1000.00"), openAccount("1000.00"), openAccount("1000.00"));
        Flux.merge(Flux.fromIterable(others).map(other -> send(other, ana, "orden", 20)), 3).blockLast();

        assertEquals(61, entriesOf(ana).size());
        assertEquals(0, entriesOutOfOrder(ana));
    }

    /** Pasa de verdad: al sincronizarse, el reloj de Docker en Windows retrocede cerca de un segundo. */
    @Test
    void theOrderSurvivesAClockThatGoesBack() {
        Holder ana = openAccount("100.00");
        Holder luis = openAccount("0");
        send(ana, luis, "antes", 1).blockLast();
        owner.update("""
                UPDATE journal_entry SET recorded_at = recorded_at + interval '1 hour'
                WHERE journal_entry_id = ?""", entriesOf(ana).getFirst());

        send(ana, luis, "despues", 2).blockLast();

        assertEquals(4, entriesOf(ana).size());
        assertEquals(0, entriesOutOfOrder(ana));
        assertEquals(0, entriesOutOfOrder(luis));
    }

    private static int entriesOutOfOrder(Holder holder) {
        return count("""
                (SELECT recorded_at, lag(recorded_at) OVER (ORDER BY ledger_entry_id) AS previous
                 FROM ledger_entry JOIN journal_entry USING (journal_entry_id) JOIN ledger_account USING (ledger_account_id)
                 WHERE account_id = ?) t WHERE recorded_at < previous""", holder.account().value());
    }

    @Test
    void aCursorFromAnotherAccountIsRejected() {
        Holder ana = openAccount("10.00");
        Holder luis = openAccount("10.00");

        for (UUID cursor : List.of(entriesOf(luis).getFirst(), UUID.randomUUID())) {
            var error = assertThrows(BusinessException.class, () -> page(ana, Optional.of(cursor), 5));
            assertEquals(ErrorCode.INVALID_QUERY, error.code());
        }
    }

    private MovementPage page(Holder holder, Optional<UUID> cursor, int size) {
        return listMovements.list(holder.subject(), holder.account(), cursor, size).block();
    }

    private Flux<?> send(Holder from, Holder to, String prefix, int times) {
        return Flux.range(0, times).concatMap(i -> transfers.execute(from.sends("1", to, prefix + "-" + (1000 + i))));
    }

    private static List<UUID> entriesOf(Holder holder) {
        return owner.queryForList("""
                SELECT journal_entry_id FROM ledger_entry JOIN ledger_account USING (ledger_account_id)
                WHERE account_id = ? ORDER BY ledger_entry_id DESC""", UUID.class, holder.account().value());
    }
}
