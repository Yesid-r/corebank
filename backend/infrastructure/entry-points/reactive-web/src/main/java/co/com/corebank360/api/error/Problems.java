package co.com.corebank360.api.error;

import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.transfer.RejectionReason;
import co.com.corebank360.model.transfer.Transfer;
import java.net.URI;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.web.server.ResponseStatusException;

/** Decide qué se le cuenta al cliente de cada error (RFC 9457). Lo que no está previsto no se cuenta. */
final class Problems {
    private Problems() {
    }

    static ProblemDetail of(Throwable error) {
        return switch (error) {
            case BusinessException e -> problem(statusOf(e.code()), e.code().name(), e.getMessage());
            case TransferRejectedException e -> rejected(e.transfer());
            case InvalidRequestException e -> problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", e.getMessage());
            case AuthenticationServiceException e -> problem(HttpStatus.SERVICE_UNAVAILABLE, "IDENTITY_UNAVAILABLE",
                    "No se pudo comprobar la identidad");
            case ResponseStatusException e -> fromFramework(e.getStatusCode());
            default -> problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Ocurrió un error inesperado");
        };
    }

    // Sin rama por defecto: un código nuevo sin estado HTTP no compila.
    static HttpStatus statusOf(ErrorCode code) {
        return switch (code) {
            case INVALID_TRANSFER, INVALID_CUSTOMER, INVALID_ACCOUNT, INVALID_QUERY, INVALID_REVERSAL, INVALID_REVIEW ->
                    HttpStatus.BAD_REQUEST;
            case CUSTOMER_NOT_OPERATIONAL -> HttpStatus.FORBIDDEN;
            case CUSTOMER_NOT_FOUND, ACCOUNT_NOT_FOUND, SOURCE_ACCOUNT_NOT_FOUND, EVENT_NOT_FOUND, TRANSFER_NOT_FOUND,
                 DIFFERENCE_NOT_FOUND ->
                    HttpStatus.NOT_FOUND;
            case CUSTOMER_ALREADY_EXISTS, OPERATION_IN_PROGRESS -> HttpStatus.CONFLICT;
            case DESTINATION_NOT_FOUND, IDEMPOTENCY_KEY_REUSED, TRANSFER_NOT_REVERSIBLE, REVERSAL_NEEDS_REVIEW ->
                    HttpStatus.UNPROCESSABLE_CONTENT;
            case ACCOUNT_BUSY -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }

    private static ProblemDetail rejected(Transfer transfer) {
        RejectionReason reason = transfer.rejectionReason();
        String detail = switch (reason) {
            case INSUFFICIENT_FUNDS -> "La cuenta origen no tiene fondos suficientes";
            case ACCOUNT_NOT_OPERATIONAL -> "Una de las cuentas no está activa";
        };
        ProblemDetail problem = problem(HttpStatus.UNPROCESSABLE_CONTENT, reason.name(), detail);
        problem.setProperty("transferId", transfer.id().value());
        return problem;
    }

    // El mensaje de Spring puede nombrar clases y campos internos, así que se reemplaza.
    private static ProblemDetail fromFramework(HttpStatusCode code) {
        HttpStatus status = HttpStatus.valueOf(code.value());
        return switch (status) {
            case BAD_REQUEST -> problem(status, "INVALID_REQUEST",
                    "Falta un dato obligatorio o alguno no tiene el formato esperado");
            case UNAUTHORIZED -> problem(status, "UNAUTHENTICATED", "Falta una identidad válida");
            case FORBIDDEN -> problem(status, "FORBIDDEN", "Tu rol no permite esta operación");
            case NOT_FOUND -> problem(status, "NOT_FOUND", "La dirección no existe");
            default -> problem(status, status.is5xxServerError() ? "INTERNAL_ERROR" : status.name(),
                    "La solicitud no se puede atender");
        };
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("urn:corebank360:error:" + code.toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setTitle(status.getReasonPhrase());
        problem.setProperty("code", code);
        return problem;
    }
}
