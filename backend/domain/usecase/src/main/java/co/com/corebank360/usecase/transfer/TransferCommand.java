package co.com.corebank360.usecase.transfer;

import co.com.corebank360.model.idempotency.IdempotencyKey;
import co.com.corebank360.model.transfer.TransferOrder;

/** {@code identitySubject} viene del token, nunca del cuerpo de la solicitud (RN-03). */
public record TransferCommand(String identitySubject, IdempotencyKey key, TransferOrder order) {
}
