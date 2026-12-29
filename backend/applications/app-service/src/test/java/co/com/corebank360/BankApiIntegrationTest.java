package co.com.corebank360;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** La aplicación completa: HTTP real, PostgreSQL real y el usuario limitado de la API. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class BankApiIntegrationTest {
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static JdbcTemplate owner;

    @LocalServerPort
    private int port;
    private WebTestClient client;

    @DynamicPropertySource
    static void startTheDatabase(DynamicPropertyRegistry properties) {
        POSTGRES.start();
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source)
                .locations("filesystem:" + System.getProperty("corebank.migrations")).load().migrate();
        owner = new JdbcTemplate(source);
        owner.execute("CREATE USER corebank_api PASSWORD 'solo-pruebas' IN ROLE corebank_api_role");
        properties.add("adapters.r2dbc.host", POSTGRES::getHost);
        properties.add("adapters.r2dbc.port", () -> POSTGRES.getMappedPort(5432));
        properties.add("adapters.r2dbc.database", POSTGRES::getDatabaseName);
        properties.add("adapters.r2dbc.password", () -> "solo-pruebas");
    }

    @BeforeEach
    void connect() {
        client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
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
        assertEquals(1, owner.queryForObject("SELECT count(*) FROM transfer WHERE status = 'REJECTED'", Integer.class));
    }

    @Test
    void theSamePersonIsNotRegisteredTwice() {
        register("eva", "7000001", 201);
        register("otra-eva", "7.000.001", 409);
    }

    @Test
    void theContractAndTheHealthCheckAreReachable() {
        client.get().uri("/openapi.yaml").exchange().expectStatus().isOk();
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }

    private String openAccount(String user, String deposit) {
        String customer = register(user, String.valueOf(1_000_000 + user.hashCode() % 1000), 201);
        return post(user, "/api/v1/customers/" + customer + "/accounts", "abrir-" + user,
                Map.of("type", "SAVINGS", "initialDeposit", deposit, "currency", "COP"), 201);
    }

    private String register(String user, String document, int status) {
        return post(user, "/api/v1/customers", "sin-uso-aqui", Map.of("identitySubject", user, "fullName", "Persona Ficticia",
                "email", "ficticia@example.com", "document", Map.of("type", "CC", "number", document)), status);
    }

    private String transfer(String user, String from, String to, String amount, String key, int status) {
        return post(user, "/api/v1/transfers", key, Map.of("sourceAccountId", from, "destinationAccountId", to,
                "amount", amount, "currency", "COP"), status);
    }

    /** Devuelve el identificador creado, o {@code null} si se esperaba un error. */
    private String post(String user, String path, String key, Map<String, ?> body, int status) {
        Map<?, ?> response = client.post().uri(path).header("X-Local-User", user).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange()
                .expectStatus().isEqualTo(status)
                .expectBody(Map.class).returnResult().getResponseBody();
        return (String) response.get("id");
    }

    private static String balanceOf(String account) {
        return owner.queryForObject("SELECT balance::text FROM account_balance WHERE account_id = ?", String.class,
                UUID.fromString(account));
    }
}
