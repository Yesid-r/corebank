package co.com.corebank360.api.error;

import co.com.corebank360.model.transfer.Transfer;

public class TransferRejectedException extends RuntimeException {
    private final transient Transfer transfer;

    public TransferRejectedException(Transfer transfer) {
        super("Transferencia rechazada: " + transfer.rejectionReason());
        this.transfer = transfer;
    }

    Transfer transfer() {
        return transfer;
    }
}
