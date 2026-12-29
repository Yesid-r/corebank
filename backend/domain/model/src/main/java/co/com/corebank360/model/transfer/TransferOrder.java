package co.com.corebank360.model.transfer;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import java.util.Objects;

/** Lo que el cliente pide. Si existe, ya cumple RN-01 y la parte de RN-02 que no necesita la base de datos. */
public record TransferOrder(AccountId source, AccountId destination, Money amount) {
    public TransferOrder {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(amount, "amount");
        if (source.equals(destination)) {
            throw new BusinessException(ErrorCode.INVALID_TRANSFER, "Origen y destino deben ser distintos");
        }
        if (!amount.isPositive()) {
            throw new BusinessException(ErrorCode.INVALID_TRANSFER, "El importe debe ser mayor que cero");
        }
        if (!Money.COP.equals(amount.currency())) {
            throw new BusinessException(ErrorCode.INVALID_TRANSFER, "Solo se admiten transferencias en COP");
        }
    }
}
