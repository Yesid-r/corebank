package co.com.corebank360.r2dbc;

import static co.com.corebank360.r2dbc.TestBank.balanceOf;
import static co.com.corebank360.r2dbc.TestBank.count;
import static co.com.corebank360.r2dbc.TestBank.ledgerBalanceOf;
import static co.com.corebank360.r2dbc.TestBank.openAccount;
import static co.com.corebank360.r2dbc.TestBank.owner;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.transfer.Reversal;
import co.com.corebank360.r2dbc.TestBank.Holder;
import co.com.corebank360.usecase.ledger.GetHistoricalBalanceUseCase;
import co.com.corebank360.usecase.transfer.ReversalCommand;
import co.com.corebank360.usecase.transfer.ReverseTransferUseCase;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Timeout(60)
class ReversalIntegrationTest {
    private static final TestBank BANK = new TestBank(Duration.ofSeconds(15));

    private final ReactiveUnitOfWork unitOfWork = new ReactiveUnitOfWork(BANK.transaction, new SimpleMeterRegistry());
    private final TestBank.Repositories repositories = BANK.repositories();
    private final ReverseTransferUseCase reverseTransfer = new ReverseTransferUseCase(unitOfWork,
            repositories.transfers(), new R2dbcReversalRepository(BANK.database), repositories.accounts(),
            repositories.ledger(), repositories.outbox(), Clock.systemUTC());
    private final GetHistoricalBalanceUseCase historicalBalance = new GetHistoricalBalanceUseCase(unitOfWork,
            new R2dbcCustomerRepository(BANK.database), repositories.accounts(), repositories.ledger(),
            Clock.systemUTC());

    private final Holder ana = openAccount("100.00");
    private final Holder luis = openAccount("0");

    @AfterAll
    static void close() {
        BANK.pool.dispose();
    }

    @Test
    void manyRequestsAtOnceReverseOnlyOnce() {
        TransferId transfer = send(ana, luis, "80");
        // Luis tiene de sobra: a un segundo reverso no lo frenaría la falta de fondos.
        send(openAccount("500.00"), luis, "500");

        List<Reversal> results = Flux.range(0, 10)
                .flatMap(i -> reverse(transfer, Optional.empty()), 10).collectList().block();

        assertEquals(1, new HashSet<>(results.stream().map(Reversal::id).toList()).size());
        assertBalances("100.00", "500.00");
        assertEquals(1, count("outbox_event WHERE type = 'transfer.reversed' AND aggregate_id = ?", transfer.value()));
        assertEquals(1, count("journal_entry r JOIN journal_entry o ON r.reverses_entry_id = o.journal_entry_id "
                + "WHERE o.transfer_id = ?", transfer.value()));
    }

    @Test
    void ifTheMoneyIsGoneNothingMovesAndAPersonDecides() {
        TransferId transfer = send(ana, luis, "80");
        send(luis, openAccount("0"), "50");

        Reversal reversal = reverse(transfer, Optional.empty()).block();

        assertFalse(reversal.isCompleted());
        assertBalances("20.00", "30.00");
        assertEquals(1, count("reversal WHERE transfer_id = ? AND status = 'REVIEW_REQUIRED'", transfer.value()));

        send(openAccount("50.00"), luis, "50");
        assertTrue(reverse(transfer, Optional.empty()).block().isCompleted());
        assertBalances("100.00", "0.00");
    }

    /** RN-09: la corrección cambia lo que ocurrió, no lo que el banco creía. */
    @Test
    void aCorrectionInThePastDoesNotRewriteWhatWasKnown() throws InterruptedException {
        TransferId transfer = send(ana, luis, "80");
        Instant mistakeDate = owner.queryForObject("SELECT recorded_at FROM journal_entry WHERE transfer_id = ?",
                java.sql.Timestamp.class, transfer.value()).toInstant();
        Thread.sleep(20);
        Instant beforeTheCorrection = Instant.now();
        Thread.sleep(20);
        reverse(transfer, Optional.of(mistakeDate.plusMillis(1))).block();

        assertHistorical("100.00", beforeTheCorrection, null);
        assertHistorical("20.00", beforeTheCorrection, beforeTheCorrection);
        assertHistorical("20.00", mistakeDate, null);
        assertHistorical("100.00", null, null);
    }

    @Test
    void theHistoricalBalanceWaitsForAnOperationInProgress() throws Exception {
        CompletableFuture<BigDecimal> answer;
        try (var connection = owner.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try (var lock = connection.prepareStatement("SELECT 1 FROM account WHERE account_id = ? FOR NO KEY UPDATE")) {
                lock.setObject(1, ana.account().value());
                lock.executeQuery();
                answer = balance(null, null).toFuture();
                Thread.sleep(300);
                assertFalse(answer.isDone());
            }
            connection.commit();
        }
        assertEquals(new BigDecimal("100.00"), answer.join());
    }

    private void assertHistorical(String expected, Instant effectiveAt, Instant knownAt) {
        assertEquals(new BigDecimal(expected), balance(effectiveAt, knownAt).block());
    }

    private Mono<BigDecimal> balance(Instant effectiveAt, Instant knownAt) {
        return historicalBalance.get(ana.subject(), ana.account(), Optional.ofNullable(effectiveAt),
                Optional.ofNullable(knownAt)).map(found -> found.amount());
    }

    private TransferId send(Holder from, Holder to, String amount) {
        return BANK.executeTransfer().execute(from.sends(amount, to, "envio-" + amount)).block().id();
    }

    private Mono<Reversal> reverse(TransferId transfer, Optional<Instant> effectiveAt) {
        return reverseTransfer.reverse(new ReversalCommand(transfer, "Transferencia duplicada", "operador", effectiveAt));
    }

    private void assertBalances(String anas, String luiss) {
        assertEquals(new BigDecimal(anas), balanceOf(ana));
        assertEquals(new BigDecimal(luiss), balanceOf(luis));
        assertEquals(balanceOf(ana), ledgerBalanceOf(ana));
        assertEquals(balanceOf(luis), ledgerBalanceOf(luis));
    }
}
