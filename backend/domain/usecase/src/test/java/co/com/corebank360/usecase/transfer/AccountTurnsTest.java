package co.com.corebank360.usecase.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import java.time.Duration;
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

    private Disposable fill(AccountId account) {
        var never = Disposables.composite();
        for (int i = 0; i < AccountTurns.PER_ACCOUNT; i++) {
            never.add(turns.run(account, AccountId.next(), () -> Sinks.one().asMono()).subscribe());
        }
        return never;
    }

    private Mono<String> turn(AccountId source, AccountId destination) {
        return turns.run(source, destination, () -> Mono.just("hecho"));
    }
}
