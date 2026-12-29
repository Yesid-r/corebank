package co.com.corebank360.model.transfer.gateways;

import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.transfer.Transfer;
import reactor.core.publisher.Mono;

public interface TransferRepository {
    Mono<Void> save(Transfer transfer);

    Mono<Transfer> findById(TransferId id);
}
