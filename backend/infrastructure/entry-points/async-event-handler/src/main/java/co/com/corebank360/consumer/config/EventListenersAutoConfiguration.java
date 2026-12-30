package co.com.corebank360.consumer.config;

import org.reactivecommons.async.impl.config.annotations.EnableEventListeners;
import org.springframework.boot.autoconfigure.AutoConfigureOrder;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.core.Ordered;

/** Al final, para no reemplazar piezas de Spring Boot (docs/decisiones.md, 41). */
@AutoConfiguration
@AutoConfigureOrder(Ordered.LOWEST_PRECEDENCE)
@EnableEventListeners
public class EventListenersAutoConfiguration {
}
