package co.com.corebank360.api;

import static co.com.corebank360.api.ApiInput.money;
import static co.com.corebank360.api.ApiInput.required;

import co.com.corebank360.model.account.Account;
import co.com.corebank360.model.account.AccountType;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.usecase.account.OpenAccountCommand;
import co.com.corebank360.usecase.account.OpenAccountUseCase;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class AccountController {
    private final OpenAccountUseCase openAccount;

    AccountController(OpenAccountUseCase openAccount) {
        this.openAccount = openAccount;
    }

    @PostMapping("/api/v1/customers/{customerId}/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    Mono<AccountResponse> open(@PathVariable("customerId") UUID customerId,
                               @RequestHeader("Idempotency-Key") String key,
                               @RequestBody AccountRequest request) {
        return openAccount.open(new OpenAccountCommand(new CustomerId(customerId), new IdempotencyKey(key),
                        required(request.type(), "type"),
                        money(request.initialDeposit(), request.currency(), "initialDeposit")))
                .map(AccountResponse::from);
    }

    record AccountRequest(AccountType type, String initialDeposit, String currency) {
    }

    record AccountResponse(UUID id, UUID customerId, String number, String type, String currency, String status,
                           Instant createdAt) {
        static AccountResponse from(Account account) {
            return new AccountResponse(account.id().value(), account.customerId().value(), account.number().value(),
                    account.type().name(), account.currency().getCurrencyCode(), account.status().name(),
                    account.createdAt());
        }
    }
}
