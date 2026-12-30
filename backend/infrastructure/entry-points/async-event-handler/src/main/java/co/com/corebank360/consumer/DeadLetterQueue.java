package co.com.corebank360.consumer;

import java.time.Duration;
import java.util.function.Supplier;
import org.reactivecommons.async.rabbit.RabbitMQBrokerProvider;
import org.reactivecommons.async.rabbit.communications.TopologyCreator;
import org.reactivecommons.async.starter.config.ConnectionManager;
import reactor.core.publisher.Mono;
import reactor.rabbitmq.BindingSpecification;
import reactor.rabbitmq.ExchangeSpecification;
import reactor.rabbitmq.QueueSpecification;
import reactor.util.retry.Retry;

/**
 * La cola donde termina un mensaje que agotó sus reintentos. Reactive Commons lo publica con el sufijo {@code .dlq},
 * pero no crea ninguna cola que lo reciba, y sin ella el mensaje desaparece.
 *
 * <p>No es la cola {@code corebank360.subsEvents.DLQ}: a pesar del nombre, esa solo guarda los mensajes mientras
 * esperan el siguiente intento.
 */
public class DeadLetterQueue {
    public static final String NAME = "corebank360.deadLetters";

    private final Mono<Void> ready;

    public DeadLetterQueue(Supplier<ConnectionManager> connections) {
        ready = Mono.defer(() -> declare(topology(connections.get())))
                .retryWhen(Retry.backoff(Long.MAX_VALUE, Duration.ofMillis(200)).maxBackoff(Duration.ofSeconds(5)))
                .cache();
    }

    /** Termina cuando la cola existe. La crea la primera vez. */
    public Mono<Void> ready() {
        return ready;
    }

    private static TopologyCreator topology(ConnectionManager connections) {
        return ((RabbitMQBrokerProvider) connections.getProviders().get("app")).sender().getTopologyCreator();
    }

    private static Mono<Void> declare(TopologyCreator topology) {
        return topology.declare(ExchangeSpecification.exchange("domainEvents").type("topic").durable(true))
                .then(topology.declare(QueueSpecification.queue(NAME).durable(true)))
                .then(topology.bind(BindingSpecification.binding("domainEvents", "#.dlq", NAME)))
                .then();
    }
}
