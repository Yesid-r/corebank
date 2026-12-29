package co.com.corebank360.model.shared.gateways;

import java.util.function.Supplier;
import reactor.core.publisher.Mono;

/** Confirma o revierte junto todo lo que ocurre dentro de {@code work}. Puede ejecutarlo más de una vez. */
public interface UnitOfWork {
    <T> Mono<T> execute(Supplier<Mono<T>> work);
}
