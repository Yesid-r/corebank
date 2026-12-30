package co.com.corebank360.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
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
import co.com.corebank360.usecase.transfer.ReverseTransferUseCase;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

/** Tokens firmados de verdad contra un servidor de llaves local. Cada caso cambia una sola cosa de uno válido. */
@WebFluxTest(properties = {"cors.allowed-origins=http://localhost:4200",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=" + TokenTest.ISSUER,
        "spring.security.oauth2.resourceserver.jwt.audiences=corebank-api",
        "spring.security.oauth2.resourceserver.jwt.jws-algorithms=RS256"})
@ContextConfiguration(classes = ApiTest.Api.class)
class TokenTest {
    static final String ISSUER = "http://identidad.test/realms/corebank";
    private static final RSAKey BANK_KEY = newKey();
    private static final RSAKey ATTACKER_KEY = newKey();
    private static final HttpServer KEYS = publish(BANK_KEY);
    private static final TransferOrder ORDER =
            new TransferOrder(AccountId.next(), AccountId.next(), Money.cop("80"));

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

    @DynamicPropertySource
    static void useTheLocalKeys(DynamicPropertyRegistry properties) {
        properties.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + KEYS.getAddress().getPort() + "/llaves");
    }

    @AfterAll
    static void stop() {
        KEYS.stop(0);
    }

    @Test
    void aValidTokenIdentifiesTheCustomer() {
        when(executeTransfer.execute(any())).thenReturn(Mono.just(Transfer.completed(ORDER, Instant.now())));

        send(signed(BANK_KEY, valid().build())).expectStatus().isCreated();
        verify(executeTransfer).execute(argThat(command -> command.identitySubject().equals("ana")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unacceptableTokens")
    void isRejected(String reason, String token) {
        send(token).expectStatus().isUnauthorized()
                .expectHeader().valueEquals("WWW-Authenticate", "Bearer")
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.code").isEqualTo("UNAUTHENTICATED");
        verifyNoInteractions(executeTransfer);
    }

    static Stream<Arguments> unacceptableTokens() throws JOSEException {
        var tenMinutesAgo = Date.from(Instant.now().minus(Duration.ofMinutes(10)));
        // El ataque clásico: usar la llave pública, que todos conocen, como si fuera una contraseña HMAC.
        var publicKeyAsSecret = new MACSigner(BANK_KEY.toRSAPublicKey().getEncoded());
        return Stream.of(
                Arguments.of("vencido", signed(BANK_KEY, valid().expirationTime(tenMinutesAgo).build())),
                Arguments.of("de otro emisor", signed(BANK_KEY, valid().issuer("http://otro.test").build())),
                Arguments.of("para otra API", signed(BANK_KEY, valid().audience("otra-api").build())),
                Arguments.of("sin audiencia", signed(BANK_KEY, valid().audience((String) null).build())),
                Arguments.of("firmado por otro", signed(ATTACKER_KEY, valid().build())),
                Arguments.of("sin firma", new PlainJWT(valid().build()).serialize()),
                Arguments.of("firmado con la llave pública", signed(JWSAlgorithm.HS256, publicKeyAsSecret)),
                Arguments.of("texto cualquiera", "no-es-un-token"));
    }

    @Test
    void aTokenWithoutRolesCannotDoAnything() {
        send(signed(BANK_KEY, valid().claim("realm_access", null).build())).expectStatus().isForbidden();
        send(signed(BANK_KEY, valid().claim("realm_access", "customer").build())).expectStatus().isForbidden();
        verifyNoInteractions(executeTransfer);
    }

    private WebTestClient.ResponseSpec send(String token) {
        return client.post().uri("/api/v1/transfers")
                .headers(headers -> headers.setBearerAuth(token)).header("Idempotency-Key", "clave-0001")
                .contentType(MediaType.APPLICATION_JSON).bodyValue("""
                        {"sourceAccountId":"%s","destinationAccountId":"%s","amount":"80","currency":"COP"}
                        """.formatted(ORDER.source().value(), ORDER.destination().value()))
                .exchange();
    }

    private static JWTClaimsSet.Builder valid() {
        return new JWTClaimsSet.Builder().subject("ana").issuer(ISSUER).audience("corebank-api")
                .expirationTime(Date.from(Instant.now().plus(Duration.ofMinutes(5))))
                .claim("realm_access", Map.of("roles", List.of("customer")));
    }

    private static String signed(RSAKey key, JWTClaimsSet claims) {
        try {
            var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(BANK_KEY.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String signed(JWSAlgorithm algorithm, JWSSigner signer) throws JOSEException {
        var jwt = new SignedJWT(new JWSHeader.Builder(algorithm).keyID(BANK_KEY.getKeyID()).build(), valid().build());
        jwt.sign(signer);
        return jwt.serialize();
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer publish(RSAKey key) {
        try {
            byte[] keys = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/llaves", exchange -> {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, keys.length);
                exchange.getResponseBody().write(keys);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
