package co.com.corebank360.api;

import co.com.corebank360.model.account.Balance;
import co.com.corebank360.model.ledger.Movement;
import co.com.corebank360.model.ledger.MovementPage;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.usecase.account.GetBalanceUseCase;
import co.com.corebank360.usecase.ledger.GetHistoricalBalanceUseCase;
import co.com.corebank360.usecase.ledger.ListMovementsUseCase;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/** Lo que el titular consulta de su cuenta. */
@RestController
class StatementController {
    private final GetBalanceUseCase getBalance;
    private final ListMovementsUseCase listMovements;
    private final GetHistoricalBalanceUseCase getHistoricalBalance;

    StatementController(GetBalanceUseCase getBalance, ListMovementsUseCase listMovements,
                        GetHistoricalBalanceUseCase getHistoricalBalance) {
        this.getBalance = getBalance;
        this.listMovements = listMovements;
        this.getHistoricalBalance = getHistoricalBalance;
    }

    @GetMapping("/api/v1/accounts/{accountId}/balance")
    Mono<BalanceResponse> balance(Principal caller, @PathVariable("accountId") UUID accountId) {
        return getBalance.get(caller.getName(), new AccountId(accountId)).map(BalanceResponse::from);
    }

    @GetMapping("/api/v1/accounts/{accountId}/movements")
    Mono<MovementsResponse> movements(Principal caller, @PathVariable("accountId") UUID accountId,
                                      @RequestParam("cursor") Optional<UUID> cursor,
                                      @RequestParam(name = "limit", defaultValue = "20") int limit) {
        return listMovements.list(caller.getName(), new AccountId(accountId), cursor, limit)
                .map(MovementsResponse::from);
    }

    @GetMapping("/api/v1/accounts/{accountId}/historical-balance")
    Mono<HistoricalBalanceResponse> historicalBalance(Principal caller, @PathVariable("accountId") UUID accountId,
                                                      @RequestParam("effectiveAt") Optional<Instant> effectiveAt,
                                                      @RequestParam("knownAt") Optional<Instant> knownAt) {
        return getHistoricalBalance.get(caller.getName(), new AccountId(accountId), effectiveAt, knownAt)
                .map(balance -> new HistoricalBalanceResponse(accountId, balance.amount().toPlainString(),
                        balance.currency().getCurrencyCode()));
    }

    record HistoricalBalanceResponse(UUID accountId, String balance, String currency) {
    }

    record BalanceResponse(UUID accountId, String available, String currency, Instant updatedAt) {
        static BalanceResponse from(Balance balance) {
            return new BalanceResponse(balance.account().value(), balance.available().amount().toPlainString(),
                    balance.available().currency().getCurrencyCode(), balance.updatedAt());
        }
    }

    record MovementsResponse(List<MovementResponse> movements, UUID nextCursor) {
        static MovementsResponse from(MovementPage page) {
            return new MovementsResponse(page.movements().stream().map(MovementResponse::from).toList(),
                    page.next().orElse(null));
        }
    }

    record MovementResponse(UUID id, String type, String direction, String amount, String currency, UUID transferId,
                            Instant effectiveAt, Instant recordedAt) {
        static MovementResponse from(Movement movement) {
            return new MovementResponse(movement.id(), movement.type().name(), movement.isIncoming() ? "IN" : "OUT",
                    movement.amount().amount().toPlainString(), movement.amount().currency().getCurrencyCode(),
                    movement.transferId().map(id -> id.value()).orElse(null),
                    movement.effectiveAt(), movement.recordedAt());
        }
    }
}
