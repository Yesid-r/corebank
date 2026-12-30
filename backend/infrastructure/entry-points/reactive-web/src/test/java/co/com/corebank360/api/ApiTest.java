package co.com.corebank360.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

import co.com.corebank360.model.ledger.EntrySide;
import co.com.corebank360.model.ledger.HistoricalBalance;
import co.com.corebank360.model.ledger.JournalEntryType;
import co.com.corebank360.model.ledger.Movement;
import co.com.corebank360.model.ledger.MovementPage;
import co.com.corebank360.model.reconciliation.Difference;
import co.com.corebank360.model.reconciliation.Mismatch;
import co.com.corebank360.model.reconciliation.ReconciliationReport;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.model.shared.UuidV7;
import co.com.corebank360.model.transfer.RejectionReason;
import co.com.corebank360.model.transfer.Reversal;
import co.com.corebank360.model.transfer.Transfer;
import co.com.corebank360.model.transfer.TransferOrder;
import co.com.corebank360.usecase.account.FindRecipientUseCase;
import co.com.corebank360.usecase.account.GetBalanceUseCase;
import co.com.corebank360.usecase.account.ListAccountsUseCase;
import co.com.corebank360.usecase.account.OpenAccountUseCase;
import co.com.corebank360.usecase.customer.RegisterCustomerUseCase;
import co.com.corebank360.usecase.event.RepublishEventUseCase;
import co.com.corebank360.usecase.ledger.GetHistoricalBalanceUseCase;
import co.com.corebank360.usecase.ledger.ListMovementsUseCase;
import co.com.corebank360.usecase.reconciliation.ReconcileUseCase;
import co.com.corebank360.usecase.reconciliation.ReviewDifferencesUseCase;
import co.com.corebank360.usecase.transfer.ExecuteTransferUseCase;
import co.com.corebank360.usecase.transfer.ReversalCommand;
import co.com.corebank360.usecase.transfer.ReverseTransferUseCase;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.tracing.Tracer;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

@WebFluxTest(properties = {"cors.allowed-origins=http://localhost:4200",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/llaves"})
@ContextConfiguration(classes = ApiTest.Api.class)
class ApiTest {
    private static final AccountId SOURCE = AccountId.next();
    private static final AccountId DESTINATION = AccountId.next();
    private static final TransferOrder ORDER = new TransferOrder(SOURCE, DESTINATION, Money.cop("80"));
    private static final Instant NOW = Instant.parse("2026-12-29T10:15:30.123456Z");

    @Configuration
    @ComponentScan("co.com.corebank360.api")
    static class Api {
        @Bean
        MeterRegistry metrics() {
            return new SimpleMeterRegistry();
        }

        @Bean
        Tracer tracer() {
            return Tracer.NOOP;
        }
    }

    @Autowired
    private WebTestClient client;
    @MockitoBean
    private ExecuteTransferUseCase executeTransfer;
    @MockitoBean
    private OpenAccountUseCase openAccount;
    @MockitoBean
    private RegisterCustomerUseCase registerCustomer;
    @MockitoBean
    private GetBalanceUseCase getBalance;
    @MockitoBean
    private ListMovementsUseCase listMovements;
    @MockitoBean
    private RepublishEventUseCase republishEvent;
    @MockitoBean
    private ListAccountsUseCase listAccounts;
    @MockitoBean
    private FindRecipientUseCase findRecipient;
    @MockitoBean
    private ReconcileUseCase reconcile;
    @MockitoBean
    private ReviewDifferencesUseCase reviewDifferences;
    @MockitoBean
    private ReverseTransferUseCase reverseTransfer;
    @MockitoBean
    private GetHistoricalBalanceUseCase getHistoricalBalance;

    @Test
    void aCompletedTransferIsCreatedInTheNameOfTheCaller() {
        when(executeTransfer.execute(any())).thenReturn(Mono.just(Transfer.completed(ORDER, NOW)));

        send(transferOf("80.00")).expectStatus().isCreated().expectBody()
                .jsonPath("$.amount").isEqualTo("80.00")
                .jsonPath("$.status").isEqualTo("COMPLETED")
                .jsonPath("$.createdAt").isEqualTo("2026-12-29T10:15:30.123456Z");
        verify(executeTransfer).execute(argThat(command ->
                command.identitySubject().equals("ana") && command.order().equals(ORDER)));
    }

    @Test
    void onlyAnOperatorSendsAnEventAgain() {
        var event = UuidV7.next();
        when(republishEvent.republish(event)).thenReturn(Mono.empty());

        republishAs("customer", event).expectStatus().isForbidden();
        verifyNoInteractions(republishEvent);
        republishAs("operator", event).expectStatus().isAccepted();
    }

    @Test
    void anOperatorReversesATransferAndACustomerCannot() {
        var transfer = TransferId.next();
        when(reverseTransfer.reverse(any())).thenReturn(Mono.just(Reversal.completed(transfer, "Duplicada", "eva", NOW)));

        reverseAs("customer", transfer).expectStatus().isForbidden();
        verifyNoInteractions(reverseTransfer);
        reverseAs("operator", transfer).expectStatus().isCreated().expectBody()
                .jsonPath("$.status").isEqualTo("COMPLETED").jsonPath("$.transferId").isEqualTo(transfer.value().toString());
        verify(reverseTransfer).reverse(new ReversalCommand(transfer, "Duplicada", "eva", Optional.of(NOW)));
    }

    @Test
    void aReversalThatNeedsReviewIsNotReportedAsDone() {
        var transfer = TransferId.next();
        when(reverseTransfer.reverse(any()))
                .thenReturn(Mono.just(Reversal.needingReview(transfer, "Duplicada", "eva", NOW)));

        reverseAs("operator", transfer).expectStatus().isEqualTo(422).expectBody()
                .jsonPath("$.code").isEqualTo("REVERSAL_NEEDS_REVIEW");
    }

    private WebTestClient.ResponseSpec reverseAs(String role, TransferId transfer) {
        return client.mutateWith(mockJwt().jwt(jwt -> jwt.subject("eva")).authorities(new SimpleGrantedAuthority("ROLE_" + role)))
                .post().uri("/api/v1/transfers/{id}/reversals", transfer.value())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"reason\":\"Duplicada\",\"effectiveAt\":\"" + NOW + "\"}").exchange();
    }

    @Test
    void theHistoricalBalanceReceivesBothDatesAndCanBeNegative() {
        when(getHistoricalBalance.get("ana", SOURCE, Optional.of(NOW), Optional.empty()))
                .thenReturn(Mono.just(new HistoricalBalance(new java.math.BigDecimal("-5.00"), Money.COP)));

        client.mutateWith(mockJwt().jwt(jwt -> jwt.subject("ana")).authorities(new SimpleGrantedAuthority("ROLE_customer")))
                .get().uri("/api/v1/accounts/{id}/historical-balance?effectiveAt={at}", SOURCE.value(), NOW).exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.balance").isEqualTo("-5.00");
    }

    @Test
    void theReconciliationReportShowsBothBalances() {
        var difference = new Difference(UuidV7.next(), new Mismatch(SOURCE, new java.math.BigDecimal("101.00"),
                new java.math.BigDecimal("100.00")));
        when(reconcile.reconcile()).thenReturn(Mono.just(
                new ReconciliationReport(UuidV7.next(), NOW, 7, true, List.of(difference))));

        var customer = client.mutateWith(mockJwt().authorities(new SimpleGrantedAuthority("ROLE_customer")));
        customer.post().uri("/api/v1/reconciliations").exchange().expectStatus().isForbidden();
        customer.get().uri("/api/v1/reconciliation-differences").exchange().expectStatus().isForbidden();
        client.mutateWith(mockJwt().authorities(new SimpleGrantedAuthority("ROLE_operator")))
                .post().uri("/api/v1/reconciliations").exchange().expectStatus().isCreated().expectBody()
                .jsonPath("$.ledgerBalanced").isEqualTo(true)
                .jsonPath("$.differences[0].operationalBalance").isEqualTo("101.00")
                .jsonPath("$.differences[0].ledgerBalance").isEqualTo("100.00");
    }

    private WebTestClient.ResponseSpec republishAs(String role, java.util.UUID event) {
        return client.mutateWith(mockJwt().authorities(new SimpleGrantedAuthority("ROLE_" + role)))
                .post().uri("/api/v1/events/{id}/republish", event).exchange();
    }

    @Test
    void aRejectedTransferIsAProblemThatNamesTheTransfer() {
        var rejected = Transfer.rejected(ORDER, RejectionReason.INSUFFICIENT_FUNDS, NOW);
        when(executeTransfer.execute(any())).thenReturn(Mono.just(rejected));

        send(transferOf("80.00")).expectStatus().isEqualTo(422)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON).expectBody()
                .jsonPath("$.code").isEqualTo("INSUFFICIENT_FUNDS")
                .jsonPath("$.type").isEqualTo("urn:corebank360:error:insufficient-funds")
                .jsonPath("$.status").isEqualTo(422)
                .jsonPath("$.transferId").isEqualTo(rejected.id().value().toString());
    }

    // La tabla de docs/business-rules.md, escrita otra vez para que un cambio accidental falle.
    @ParameterizedTest
    @CsvSource({"INVALID_TRANSFER,400", "INVALID_CUSTOMER,400", "INVALID_ACCOUNT,400", "INVALID_QUERY,400",
            "ACCOUNT_NOT_FOUND,404", "CUSTOMER_NOT_OPERATIONAL,403",
            "CUSTOMER_NOT_FOUND,404", "SOURCE_ACCOUNT_NOT_FOUND,404", "CUSTOMER_ALREADY_EXISTS,409",
            "OPERATION_IN_PROGRESS,409", "DESTINATION_NOT_FOUND,422", "IDEMPOTENCY_KEY_REUSED,422", "ACCOUNT_BUSY,503"})
    void eachBusinessErrorHasItsStatus(ErrorCode code, int status) {
        when(executeTransfer.execute(any())).thenReturn(Mono.error(new BusinessException(code, "motivo")));

        send(transferOf("80.00")).expectStatus().isEqualTo(status).expectBody()
                .jsonPath("$.code").isEqualTo(code.name())
                .jsonPath("$.detail").isEqualTo("motivo");
    }

    @Test
    void aBusyAccountTellsWhenToRetry() {
        when(executeTransfer.execute(any())).thenReturn(
                Mono.error(new BusinessException(ErrorCode.ACCOUNT_BUSY, "ocupada")));

        send(transferOf("80.00")).expectHeader().valueEquals("Retry-After", "1");
    }

    @Test
    void anUnexpectedErrorRevealsNothing() {
        when(executeTransfer.execute(any())).thenReturn(
                Mono.error(new IllegalStateException("tabla account_balance en 10.0.0.5")));

        send(transferOf("80.00")).expectStatus().isEqualTo(500).expectBody(String.class)
                .value(not(containsString("account_balance")))
                .value(containsString("INTERNAL_ERROR"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "0.001", "1e3", "abc", "", "123456789012345678"})
    void rejectsAnAmountThatIsNotExact(String amount) {
        send(transferOf(amount)).expectStatus().isBadRequest().expectBody()
                .jsonPath("$.code").isEqualTo("INVALID_REQUEST");
        verifyNoInteractions(executeTransfer);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{", "", "[]", "{\"sourceAccountId\":\"no-es-uuid\"}"})
    void rejectsAnIncompleteBodyWithoutShowingInternals(String body) {
        send(body).expectStatus().isBadRequest()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON).expectBody(String.class)
                .value(containsString("INVALID_REQUEST"))
                .value(not(containsString("co.com")));
    }

    @Test
    void theKeyIsMandatory() {
        as("customer").post().uri("/api/v1/transfers")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(transferOf("80.00")).exchange()
                .expectStatus().isBadRequest();
        verifyNoInteractions(executeTransfer);
    }

    @Test
    void withoutIdentityNothingIsExecuted() {
        client.post().uri("/api/v1/transfers").header("Idempotency-Key", "clave-0001")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(transferOf("80.00")).exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals("WWW-Authenticate", "Bearer")
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectHeader().valueEquals("Cache-Control", "no-store");
        verifyNoInteractions(executeTransfer);
    }

    // En estas pruebas nadie publica las llaves, así que ningún token se puede comprobar.
    @Test
    void ifTheTokenCannotBeCheckedNobodyEnters() {
        String token = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJhbmEifQ.c2luLWZpcm1h";
        client.post().uri("/api/v1/transfers").headers(headers -> headers.setBearerAuth(token)).exchange()
                .expectStatus().isEqualTo(503).expectHeader().valueEquals("Retry-After", "1")
                .expectBody().jsonPath("$.code").isEqualTo("IDENTITY_UNAVAILABLE");
        verifyNoInteractions(executeTransfer);
    }

    @ParameterizedTest
    @CsvSource({"customer,/api/v1/customers", "operator,/api/v1/transfers", "operator,/api/v1/accounts/x/balance",
            "operator,/api/v1/ruta-sin-regla"})
    void eachRoleOnlyDoesItsWork(String role, String path) {
        as(role).post().uri(path).contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .expectStatus().isForbidden().expectBody().jsonPath("$.code").isEqualTo("FORBIDDEN");
        verifyNoInteractions(executeTransfer, registerCustomer, openAccount);
    }

    @Test
    void movementsArriveInPages() {
        var movement = new Movement(UuidV7.next(), JournalEntryType.OPENING, EntrySide.CREDIT, Money.cop("5"),
                Optional.empty(), NOW, NOW);
        var cursor = UuidV7.next();
        when(listMovements.list("ana", SOURCE, Optional.of(cursor), 1))
                .thenReturn(Mono.just(new MovementPage(List.of(movement), Optional.empty())));

        as("customer").get().uri("/api/v1/accounts/{id}/movements?limit=1&cursor={cursor}", SOURCE.value(), cursor)
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.movements[0].direction").isEqualTo("IN")
                .jsonPath("$.movements[0].amount").isEqualTo("5.00")
                .jsonPath("$.nextCursor").isEqualTo(null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cursor=no-es-uuid", "limit=muchos"})
    void rejectsAnUnreadableQuery(String query) {
        as("customer").get().uri("/api/v1/accounts/" + SOURCE.value() + "/movements?" + query).exchange()
                .expectStatus().isBadRequest().expectBody().jsonPath("$.code").isEqualTo("INVALID_REQUEST");
    }

    @Test
    void unknownRoutesAndMethodsAreAlsoProblems() {
        as("customer").get().uri("/api/v1/transfers/nada").exchange()
                .expectStatus().isNotFound().expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
        as("customer").get().uri("/api/v1/transfers").exchange()
                .expectStatus().isEqualTo(405).expectHeader().valueEquals("Allow", "POST")
                .expectBody().jsonPath("$.code").isEqualTo("METHOD_NOT_ALLOWED");
    }

    @ParameterizedTest
    @CsvSource({"http://localhost:4200,200", "http://otro-sitio.example,403"})
    void onlyOurWebsiteMayCallFromABrowser(String origin, int status) {
        client.options().uri("http://api.test/api/v1/transfers").header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,idempotency-key,content-type").exchange()
                .expectStatus().isEqualTo(status);
    }

    private WebTestClient.ResponseSpec send(String body) {
        return as("customer").post().uri("/api/v1/transfers")
                .header("Idempotency-Key", "clave-0001")
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }

    private WebTestClient as(String role) {
        return client.mutateWith(mockJwt().jwt(token -> token.subject("ana"))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private static String transferOf(String amount) {
        return """
                {"sourceAccountId":"%s","destinationAccountId":"%s","amount":"%s","currency":"COP"}
                """.formatted(SOURCE.value(), DESTINATION.value(), amount);
    }
}
