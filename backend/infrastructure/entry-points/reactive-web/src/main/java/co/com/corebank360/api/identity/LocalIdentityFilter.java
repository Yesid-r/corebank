package co.com.corebank360.api.identity;

import java.security.Principal;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Cree lo que diga la cabecera {@code X-Local-User}, sin comprobarlo. Solo existe con el perfil {@code local},
 * para probar la API antes de tener Keycloak. CB-007 lo elimina.
 */
@Component
@Profile("local")
@Order(RequireIdentityFilter.ORDER - 1)
class LocalIdentityFilter implements WebFilter {
    static final String HEADER = "X-Local-User";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String user = exchange.getRequest().getHeaders().getFirst(HEADER);
        if (user == null || user.isBlank()) {
            return chain.filter(exchange);
        }
        Principal principal = () -> user;
        return chain.filter(exchange.mutate().principal(Mono.just(principal)).build());
    }
}
