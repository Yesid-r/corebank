package co.com.corebank360.usecase.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

@Timeout(20)
class AccountTurnsTest {
    private static final AccountId SHOP = AccountId.next();

    private final AccountTurns turns = new AccountTurns();
    private final AtomicInteger working = new AtomicInteger();

    @Test
    void aBusyAccountDoesNotTakeTheTurnsOfTheOthers() {
        Disposable shopSales = fill(SHOP);
        assertEquals(1 + AccountTurns.PER_ACCOUNT, turns.accountsInProgress());

        // La cuenta ocupada puede ser la que paga o la que recibe.
        for (var busy : new Mono<?>[] {turn(SHOP, AccountId.next()), turn(AccountId.next(), SHOP)}) {
            StepVerifier.withVirtualTime(() -> busy)
                    .thenAwait(Duration.ofSeconds(6))
                    .verifyErrorSatisfies(error ->
                            assertEquals(ErrorCode.ACCOUNT_BUSY, assertInstanceOf(BusinessException.class, error).code()));
        }
        assertEquals("hecho", turn(AccountId.next(), AccountId.next()).block());

        shopSales.dispose();
        assertEquals("hecho", turn(SHOP, AccountId.next()).block());
        assertEquals(0, turns.accountsInProgress());
    }

    @Test
    void everyoneGetsATurnAndNoMoreThanTheLimitWorkAtOnce() {
        var most = new AtomicInteger();
        long done = Flux.range(0, 100)
                .flatMap(_ -> turns.run(SHOP, AccountId.next(), () -> Mono.fromCallable(working::incrementAndGet)
                        .doOnNext(now -> most.accumulateAndGet(now, Math::max))
                        .delayElement(Duration.ofMillis(2))
                        .doOnNext(_ -> working.decrementAndGet())), 100)
                .count().block();

        assertEquals(100, done);
        assertEquals(AccountTurns.PER_ACCOUNT, most.get());
        assertEquals(0, turns.accountsInProgress());
    }

    @Test
    void aFailureReturnsTheTurn() {
        for (int i = 0; i <= AccountTurns.PER_ACCOUNT; i++) {
            StepVerifier.create(turns.run(SHOP, AccountId.next(), () -> Mono.error(new IllegalStateException("falla"))))
                    .verifyErrorMessage("falla");
        }
        assertEquals(0, turns.accountsInProgress());
    }

    @Test
    void nobodyOvertakesWhoArrivedFirst() {
        AccountId other = AccountId.next();
        var order = new ArrayList<String>();
        var shopSales = new ArrayDeque<Disposable>();
        for (int i = 0; i < AccountTurns.PER_ACCOUNT; i++) {
            shopSales.add(hold(SHOP, AccountId.next()));
        }
        Disposable otherSales = fill(other);

        // La primera necesita las dos cuentas ocupadas; la segunda, solo una. La tercera no tiene que ver con ellas.
        arrive(SHOP, other, "primera", order);
        arrive(SHOP, AccountId.next(), "segunda", order);
        arrive(AccountId.next(), AccountId.next(), "tercera", order);
        assertEquals(List.of("tercera"), order);

        shopSales.remove().dispose();
        assertEquals(List.of("tercera"), order);
        otherSales.dispose();
        assertEquals(List.of("tercera", "primera", "segunda"), order);

        shopSales.forEach(Disposable::dispose);
        assertEquals(0, turns.accountsInProgress());
    }

    @Test
    void whoStopsWaitingLetsTheNextOnePass() {
        AccountId busy = AccountId.next();
        Disposable busySales = fill(busy);
        Disposable firstSale = hold(SHOP, AccountId.next());
        for (int i = 1; i < AccountTurns.PER_ACCOUNT; i++) {
            hold(SHOP, AccountId.next());
        }
        var order = new ArrayList<String>();
        Disposable impatient = arrive(busy, SHOP, "se va", order);
        arrive(SHOP, AccountId.next(), "sigue", order);

        firstSale.dispose();
        assertEquals(List.of(), order);

        impatient.dispose();
        assertEquals(List.of("sigue"), order);
        busySales.dispose();
    }

    @Test
    void waitingForABusyAccountDoesNotStopTheRestOfTheCustomer() {
        AccountId customer = AccountId.next();
        Disposable shopSales = fill(SHOP);
        var order = new ArrayList<String>();
        for (int i = 0; i <= AccountTurns.PER_ACCOUNT; i++) {
            arrive(customer, SHOP, "compra", order);
        }

        arrive(customer, AccountId.next(), "arriendo", order);
        assertEquals(List.of("arriendo"), order);

        shopSales.dispose();
        assertEquals(2 + AccountTurns.PER_ACCOUNT, order.size());
        assertEquals(0, turns.accountsInProgress());
    }

    private Disposable arrive(AccountId source, AccountId destination, String name, List<String> order) {
        return turns.run(source, destination, () -> Mono.fromRunnable(() -> order.add(name))).subscribe();
    }

    private Disposable hold(AccountId source, AccountId destination) {
        return turns.run(source, destination, () -> Sinks.one().asMono()).subscribe();
    }

    private Disposable fill(AccountId account) {
        var never = Disposables.composite();
        for (int i = 0; i < AccountTurns.PER_ACCOUNT; i++) {
            never.add(hold(account, AccountId.next()));
        }
        return never;
    }

    private Mono<String> turn(AccountId source, AccountId destination) {
        return turns.run(source, destination, () -> Mono.just("hecho"));
    }
}
