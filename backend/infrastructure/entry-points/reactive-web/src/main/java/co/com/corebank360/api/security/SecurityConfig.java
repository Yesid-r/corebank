package co.com.corebank360.api.security;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtReactiveAuthenticationManager;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/**
 * Quién puede entrar. La firma, el emisor, la audiencia y el vencimiento del token se configuran en
 * {@code application.yaml}. De quién es cada cuenta lo decide el caso de uso, no un rol.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    SecurityWebFilterChain apiSecurity(ServerHttpSecurity http, ReactiveJwtDecoder tokens) {
        // El error sigue hasta ProblemHandler, que le da el mismo formato que a los demás.
        ServerAuthenticationEntryPoint unauthenticated =
                (exchange, error) -> Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return http
                .authorizeExchange(routes -> routes
                        .pathMatchers(HttpMethod.GET, "/actuator/health/**", "/openapi.yaml").permitAll()
                        // El reverso va primero: también empieza por /transfers, pero es una operación del banco.
                        .pathMatchers("/api/v1/customers/**", "/api/v1/events/**", "/api/v1/transfers/*/reversals",
                                "/api/v1/reconciliations", "/api/v1/reconciliation-differences/**")
                        .hasRole("operator")
                        .pathMatchers("/api/v1/transfers/**", "/api/v1/accounts/**", "/api/v1/recipients/*").hasRole("customer")
                        .anyExchange().denyAll())
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(unauthenticated)
                        .jwt(jwt -> jwt.authenticationManager(authenticateWith(tokens))))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthenticated)
                        .accessDeniedHandler((exchange, error) ->
                                Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN))))
                // CSRF abusa de las cookies que el navegador envía solo. Aquí no hay cookies.
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                // Las cabeceras las pone SecurityHeadersConfig, también en los errores.
                .headers(ServerHttpSecurity.HeaderSpec::disable)
                .build();
    }

    // No poder comprobar un token no es lo mismo que recibir uno malo: es una falla nuestra, y se puede reintentar.
    private static ReactiveAuthenticationManager authenticateWith(ReactiveJwtDecoder tokens) {
        var manager = new JwtReactiveAuthenticationManager(token -> tokens.decode(token)
                .onErrorMap(error -> !(error instanceof JwtException),
                        error -> new AuthenticationServiceException("No se obtuvieron las llaves", error)));
        manager.setJwtAuthenticationConverter(new ReactiveJwtAuthenticationConverterAdapter(rolesFromKeycloak()));
        return manager;
    }

    private static JwtAuthenticationConverter rolesFromKeycloak() {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(token -> roles(token).toList());
        return converter;
    }

    // Keycloak pone los roles en realm_access.roles. Si falta o tiene otra forma, no hay roles.
    private static Stream<GrantedAuthority> roles(Jwt token) {
        return token.getClaims().get("realm_access") instanceof Map<?, ?> access
                && access.get("roles") instanceof List<?> roles
                ? roles.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                : Stream.empty();
    }
}
