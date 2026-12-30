package co.com.corebank360.consumer.config;

import co.com.corebank360.consumer.DeadLetterQueue;
import co.com.corebank360.consumer.TransferAuditHandler;
import java.util.Map;
import org.reactivecommons.async.api.HandlerRegistry;
import org.reactivecommons.async.api.handlers.DomainEventHandler;
import org.reactivecommons.async.starter.config.ConnectionManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EventHandlersConfig {

    @Bean
    DeadLetterQueue deadLetterQueue(ObjectProvider<ConnectionManager> connections) {
        return new DeadLetterQueue(connections::getObject);
    }

    // Nada se procesa hasta que exista dónde dejar lo que falle.
    @Bean
    @SuppressWarnings("rawtypes")
    HandlerRegistry handlerRegistry(TransferAuditHandler audit, DeadLetterQueue deadLetters) {
        DomainEventHandler<Map> record = event -> deadLetters.ready().then(audit.handle(event));
        return HandlerRegistry.register()
                .listenEvent("transfer.completed", record, Map.class)
                .listenEvent("transfer.reversed", record, Map.class);
    }
}
