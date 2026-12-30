package co.com.corebank360.events.config;

import org.reactivecommons.async.impl.config.annotations.EnableDomainEventBus;
import org.springframework.boot.autoconfigure.AutoConfigureOrder;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.core.Ordered;

/**
 * Se carga al final a propósito. Reactive Commons crea su propio convertidor de JSON y su propio registro de
 * métricas si todavía no hay uno; cargado antes que Spring Boot, los suyos reemplazarían a los de toda la API.
 */
@AutoConfiguration
@AutoConfigureOrder(Ordered.LOWEST_PRECEDENCE)
@EnableDomainEventBus
public class EventBusAutoConfiguration {
}
