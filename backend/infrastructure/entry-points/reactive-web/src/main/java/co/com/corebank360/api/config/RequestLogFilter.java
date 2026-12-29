package co.com.corebank360.api.config;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Una línea por solicitud. El identificador de la traza lo agrega el patrón del log. Se anota la ruta
 * declarada, nunca la recibida: lo que escribe quien llama no debe llegar al log.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestLogFilter implements WebFilter {
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        long start = System.nanoTime();
        // Al confirmar la respuesta ya se conoce el estado final, incluso si lo decidió ProblemHandler.
        exchange.getResponse().beforeCommit(() -> Mono.fromRunnable(() -> LOG.info("{} {} {} {} ms",
                exchange.getRequest().getMethod(),
                exchange.getAttributeOrDefault(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "(sin ruta)"),
                exchange.getResponse().getStatusCode(),
                Duration.ofNanos(System.nanoTime() - start).toMillis())));
        return chain.filter(exchange);
    }
}
