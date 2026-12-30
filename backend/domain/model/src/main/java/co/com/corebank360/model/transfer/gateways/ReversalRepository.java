package co.com.corebank360.model.transfer.gateways;

import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.transfer.Reversal;
import reactor.core.publisher.Mono;

public interface ReversalRepository {
    Mono<Void> save(Reversal reversal);

    Mono<Reversal> findCompleted(TransferId transfer);
}
