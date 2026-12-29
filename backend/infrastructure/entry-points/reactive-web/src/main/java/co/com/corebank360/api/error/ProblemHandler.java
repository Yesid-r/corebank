package co.com.corebank360.api.error;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.codec.HttpMessageWriter;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.reactive.result.view.ViewResolver;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

/** Único lugar que convierte errores en respuestas: controladores, filtros y rutas que no existen. */
@Component
@Order(-2) // Antes que el manejador de Spring Boot, que usa -1 y otro formato.
class ProblemHandler implements WebExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ProblemHandler.class);
    private static final String RETRY_AFTER_SECONDS = "1";

    private final ServerResponse.Context context;
    private final MeterRegistry metrics;
    private final Tracer tracer;

    ProblemHandler(ServerCodecConfigurer codecs, MeterRegistry metrics, Tracer tracer) {
        this.context = new ResponseContext(codecs.getWriters());
        this.metrics = metrics;
        this.tracer = tracer;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(error);
        }
        ProblemDetail problem = Problems.of(error);
        // Solo el código: un identificador como etiqueta crearía una serie nueva por cada cliente.
        metrics.counter("corebank.api.errors", "code", String.valueOf(problem.getProperties().get("code"))).increment();
        var trace = tracer.currentTraceContext().context();
        if (trace != null) {
            problem.setProperty("traceId", trace.traceId());
        }
        if (problem.getStatus() == HttpStatus.INTERNAL_SERVER_ERROR.value()
                || error instanceof AuthenticationServiceException) {
            LOG.error("Error inesperado en {} {}", exchange.getRequest().getMethod(),
                    exchange.getRequest().getPath().value(), error);
        }
        return ServerResponse.status(problem.getStatus())
                .headers(headers -> addHeaders(headers, problem, error))
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyValue(problem)
                .flatMap(response -> response.writeTo(exchange, context));
    }

    private static void addHeaders(HttpHeaders headers, ProblemDetail problem, Throwable error) {
        if (error instanceof ResponseStatusException e) {
            headers.putAll(e.getHeaders()); // Por ejemplo, Allow en un 405.
        }
        if (problem.getStatus() == HttpStatus.SERVICE_UNAVAILABLE.value()) {
            headers.set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        }
        if (problem.getStatus() == HttpStatus.UNAUTHORIZED.value()) {
            headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
    }

    private record ResponseContext(List<HttpMessageWriter<?>> messageWriters) implements ServerResponse.Context {
        @Override
        public List<ViewResolver> viewResolvers() {
            return List.of();
        }
    }
}
