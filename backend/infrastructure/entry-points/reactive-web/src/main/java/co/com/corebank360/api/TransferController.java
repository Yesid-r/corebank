package co.com.corebank360.api;

import static co.com.corebank360.api.ApiInput.money;
import static co.com.corebank360.api.ApiInput.required;

import co.com.corebank360.api.error.TransferRejectedException;
import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.model.transfer.TransferOrder;
import co.com.corebank360.usecase.transfer.ExecuteTransferUseCase;
import co.com.corebank360.usecase.transfer.TransferCommand;
import java.security.Principal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
class TransferController {
    private final ExecuteTransferUseCase executeTransfer;

    TransferController(ExecuteTransferUseCase executeTransfer) {
        this.executeTransfer = executeTransfer;
    }

    // Quién envía el dinero sale de la identidad verificada, nunca del cuerpo de la solicitud (RN-03).
    @PostMapping("/api/v1/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    Mono<TransferResponse> transfer(Principal caller,
                                    @RequestHeader("Idempotency-Key") String key,
                                    @RequestBody TransferRequest request) {
        var order = new TransferOrder(
                new AccountId(required(request.sourceAccountId(), "sourceAccountId")),
                new AccountId(required(request.destinationAccountId(), "destinationAccountId")),
                money(request.amount(), request.currency(), "amount"));
        return executeTransfer.execute(new TransferCommand(caller.getName(), new IdempotencyKey(key), order))
                .map(TransferController::completedOrFail);
    }

    // El rechazo ya quedó guardado. Se convierte en error aquí, fuera de la transacción, para no revertirlo.
    private static TransferResponse completedOrFail(Transfer transfer) {
        if (!transfer.isCompleted()) {
            throw new TransferRejectedException(transfer);
        }
        return TransferResponse.from(transfer);
    }

    record TransferRequest(UUID sourceAccountId, UUID destinationAccountId, String amount, String currency) {
    }

    record TransferResponse(UUID id, UUID sourceAccountId, UUID destinationAccountId, String amount, String currency,
                            String status, Instant createdAt) {
        static TransferResponse from(Transfer transfer) {
            var order = transfer.order();
            return new TransferResponse(transfer.id().value(), order.source().value(), order.destination().value(),
                    order.amount().amount().toPlainString(), order.amount().currency().getCurrencyCode(),
                    transfer.status().name(), transfer.createdAt());
        }
    }
}
