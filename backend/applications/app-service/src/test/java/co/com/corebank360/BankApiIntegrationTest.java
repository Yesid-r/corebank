package co.com.corebank360;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/** La aplicación completa: HTTP, PostgreSQL y Keycloak reales, con el realm y las migraciones del repositorio. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTracing
@ExtendWith(OutputCaptureExtension.class)
class BankApiIntegrationTest {
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("keycloak/keycloak:26.8.4")
            .withCommand("start-dev", "--import-realm")
            .withEnv("DEMO_USERS_PASSWORD", "solo-pruebas")
            .withCopyFileToContainer(MountableFile.forHostPath(System.getProperty("corebank.realm")),
                    "/opt/keycloak/data/import/corebank-realm.json")
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/realms/corebank").forPort(8080).withStartupTimeout(Duration.ofMinutes(3)));
    // Los identificadores que el realm de ejemplo asigna a sus usuarios.
    private static final Map<String, String> SUBJECTS = Map.of(
            "ana", "0197f000-0000-7000-8000-000000000001", "luis", "0197f000-0000-7000-8000-000000000002");
    private static final Map<String, String> TOKENS = new ConcurrentHashMap<>();
    private static JdbcTemplate owner;

    @LocalServerPort
    private int port;
    private WebTestClient client;

    @DynamicPropertySource
    static void startTheServices(DynamicPropertyRegistry properties) {
        Startables.deepStart(POSTGRES, KEYCLOAK).join();
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source)
                .locations("filesystem:" + System.getProperty("corebank.migrations")).load().migrate();
        owner = new JdbcTemplate(source);
        owner.execute("CREATE USER corebank_api PASSWORD 'solo-pruebas' IN ROLE corebank_api_role");
        properties.add("adapters.r2dbc.host", POSTGRES::getHost);
        properties.add("adapters.r2dbc.port", () -> POSTGRES.getMappedPort(5432));
        properties.add("adapters.r2dbc.database", POSTGRES::getDatabaseName);
        properties.add("adapters.r2dbc.password", () -> "solo-pruebas");
        // Nadie escucha en ese puerto: todo lo que se prueba aquí debe funcionar sin RabbitMQ.
        properties.add("RABBIT_PORT", () -> 1);
        properties.add("RABBIT_PASSWORD", () -> "solo-pruebas");
        properties.add("IDENTITY_ISSUER", BankApiIntegrationTest::issuer);
    }

    @BeforeEach
    void connect() {
        client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(30)).build();
    }

    @Test
    void twoPeopleOpenAccountsAndOnePaysTheOther() {
        String ana = openAccount("ana", "100.00");
        String luis = openAccount("luis", "0");

        String first = transfer("ana", ana, luis, "80.00", "pago-0001", 201);
        String repeated = transfer("ana", ana, luis, "80.00", "pago-0001", 201);
        transfer("ana", ana, luis, "80.00", "pago-0002", 422);
        transfer("luis", ana, luis, "1.00", "robo-0001", 404);

        assertEquals(first, repeated);
        assertEquals("20.00", balanceOf(ana));
        assertEquals("80.00", balanceOf(luis));
        assertEquals("20.00", get("ana", ana, "balance", 200).get("available"));
        assertEquals(2, ((List<?>) get("ana", ana, "movements", 200).get("movements")).size());
        assertEquals("ACCOUNT_NOT_FOUND", get("luis", ana, "movements", 404).get("code"));
        assertEquals(1, owner.queryForObject("SELECT count(*) FROM transfer WHERE status = 'REJECTED'", Integer.class));
    }

    @Test
    void anotherPersonsAccountLooksLikeOneThatDoesNotExist() {
        String luis = tokenOf("luis");
        String someoneElses = owner.queryForObject("""
                WITH other AS (INSERT INTO customer VALUES (gen_random_uuid(), 'otra', 'CC', '8000001', 'Persona Ficticia',
                    'ficticia@example.com', 'ACTIVE') RETURNING customer_id)
                INSERT INTO account SELECT gen_random_uuid(), customer_id, '8000000001', 'SAVINGS', 'COP', 'ACTIVE'
                FROM other RETURNING account_id::text""", String.class);
        String missing = UUID.randomUUID().toString();

        assertEquals(problemOf(luis, missing), problemOf(luis, someoneElses));
    }

    // Mismo Keycloak, misma llave y misma persona, pero pedido desde un cliente que no es de esta API.
    @Test
    void aTokenIssuedForAnotherApplicationIsRejected() {
        client.post().uri("/api/v1/transfers").headers(headers -> headers.setBearerAuth(tokenFrom("admin-cli", "ana")))
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void neitherDocumentsNorTokensReachTheLogs(CapturedOutput output) {
        register("eva", "7000001", 201);
        register("otra-eva", "7.000.001", 409);
        client.post().uri("/api/v1/transfers").headers(h -> h.setBearerAuth("token-secreto")).exchange()
                .expectStatus().isUnauthorized();

        assertFalse(output.getAll().contains("7000001"));
        assertFalse(output.getAll().contains("token-secreto"));
        assertFalse(output.getAll().contains("eyJ"));
    }

    /** La solicitud entra por un hilo HTTP y termina en uno de PostgreSQL (tcp). El resumen conserva la traza. */
    @Test
    void theTraceFollowsTheRequestAcrossThreads(CapturedOutput output) {
        String trace = "4bf92f3577b34da6a3ce929d0e0e4736";
        Map<?, ?> problem = client.get().uri("/api/v1/accounts/" + UUID.randomUUID() + "/balance")
                .header("traceparent", "00-" + trace + "-00f067aa0ba902b7-01")
                .headers(headers -> headers.setBearerAuth(tokenOf("luis"))).exchange()
                .expectStatus().isNotFound().expectBody(Map.class).returnResult().getResponseBody();

        List<String> lines = output.getAll().lines().filter(line -> line.contains(trace)).toList();
        assertEquals(trace, problem.get("traceId"));
        assertTrue(lines.stream().anyMatch(line ->
                line.contains("GET /api/v1/accounts/{accountId}/balance 404 NOT_FOUND")), lines::toString);
        assertTrue(threadOf(lines.getFirst()).contains("tcp-"), lines::toString);
    }

    @Test
    void theContractAndTheHealthCheckAreReachable() {
        client.get().uri("/openapi.yaml").exchange().expectStatus().isOk();
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }

    private String openAccount(String user, String deposit) {
        String customer = register(user, String.valueOf(1_000_000 + user.hashCode() % 1000), 201);
        return post("operador", "/api/v1/customers/" + customer + "/accounts", "abrir-" + user,
                Map.of("type", "SAVINGS", "initialDeposit", deposit, "currency", "COP"), 201);
    }

    private String register(String user, String document, int status) {
        return post("operador", "/api/v1/customers", "sin-uso-aqui", Map.of(
                "identitySubject", SUBJECTS.getOrDefault(user, user), "fullName", "Persona Ficticia",
                "email", "ficticia@example.com", "document", Map.of("type", "CC", "number", document)), status);
    }

    private String transfer(String user, String from, String to, String amount, String key, int status) {
        return post(user, "/api/v1/transfers", key, Map.of("sourceAccountId", from, "destinationAccountId", to,
                "amount", amount, "currency", "COP"), status);
    }

    /** Devuelve el identificador creado, o {@code null} si se esperaba un error. */
    private String post(String user, String path, String key, Map<String, ?> body, int status) {
        Map<?, ?> response = client.post().uri(path)
                .headers(headers -> headers.setBearerAuth(tokenOf(user))).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange()
                .expectStatus().isEqualTo(status)
                .expectBody(Map.class).returnResult().getResponseBody();
        return (String) response.get("id");
    }

    private Map<?, ?> problemOf(String token, String source) {
        Map<?, ?> problem = client.post().uri("/api/v1/transfers").headers(headers -> headers.setBearerAuth(token))
                .header("Idempotency-Key", "ajena-0001").contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("sourceAccountId", source, "destinationAccountId", UUID.randomUUID().toString(),
                        "amount", "1.00", "currency", "COP"))
                .exchange().expectStatus().isNotFound()
                .expectBody(Map.class).returnResult().getResponseBody();
        assertNotNull(problem.remove("traceId")); // Es distinta en cada solicitud y no dice nada de la cuenta.
        return problem;
    }

    private static String threadOf(String logLine) {
        return logLine.split("\\[")[2];
    }

    private static String issuer() {
        return "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/corebank";
    }

    private static String tokenOf(String user) {
        return TOKENS.computeIfAbsent(user, name -> tokenFrom("corebank-terminal", name));
    }

    private static String tokenFrom(String application, String user) {
        return (String) WebTestClient.bindToServer().baseUrl(issuer())
                .responseTimeout(Duration.ofSeconds(30)).build()
                .post().uri("/protocol/openid-connect/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .bodyValue("grant_type=password&password=solo-pruebas&client_id=" + application + "&username=" + user)
                .exchange().expectStatus().isOk()
                .expectBody(Map.class).returnResult().getResponseBody().get("access_token");
    }

    private Map<?, ?> get(String user, String account, String what, int status) {
        return client.get().uri("/api/v1/accounts/" + account + "/" + what)
                .headers(headers -> headers.setBearerAuth(tokenOf(user))).exchange()
                .expectStatus().isEqualTo(status).expectBody(Map.class).returnResult().getResponseBody();
    }

    private static String balanceOf(String account) {
        return owner.queryForObject("SELECT balance::text FROM account_balance WHERE account_id = ?", String.class,
                UUID.fromString(account));
    }
}
