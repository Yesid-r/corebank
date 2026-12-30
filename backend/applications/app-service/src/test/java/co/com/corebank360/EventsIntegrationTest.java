package co.com.corebank360;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.com.corebank360.model.event.TransferCompleted;
import co.com.corebank360.model.event.gateways.OutboxRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import co.com.corebank360.usecase.event.RepublishEventUseCase;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** El camino de un evento desde Outbox hasta la auditoría, con PostgreSQL y RabbitMQ reales. */
@SpringBootTest(properties = {"outbox.poll-interval=100ms", "outbox.retry-interval=300ms",
        "app.async.app.retry-delay=200", "app.async.app.max-retries=2"})
@DirtiesContext
@Timeout(120)
class EventsIntegrationTest {
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");
    private static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.4.2-management-alpine");
    private static final String QUEUE = "cola-de-prueba";
    private static JdbcTemplate owner;

    @Autowired
    private OutboxRepository outbox;
    @Autowired
    private RepublishEventUseCase republishEvent;
    private Connection connection;
    private Channel channel;

    @DynamicPropertySource
    static void startTheServices(DynamicPropertyRegistry properties) {
        Startables.deepStart(POSTGRES, RABBIT).join();
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source)
                .locations("filesystem:" + System.getProperty("corebank.migrations")).load().migrate();
        owner = new JdbcTemplate(source);
        owner.execute("CREATE USER corebank_api PASSWORD 'solo-pruebas' IN ROLE corebank_api_role");
        properties.add("adapters.r2dbc.host", POSTGRES::getHost);
        properties.add("adapters.r2dbc.port", () -> POSTGRES.getMappedPort(5432));
        properties.add("adapters.r2dbc.database", POSTGRES::getDatabaseName);
        properties.add("adapters.r2dbc.password", () -> "solo-pruebas");
        properties.add("RABBIT_HOST", RABBIT::getHost);
        properties.add("RABBIT_PORT", RABBIT::getAmqpPort);
        properties.add("RABBIT_USER", RABBIT::getAdminUsername);
        properties.add("RABBIT_PASSWORD", RABBIT::getAdminPassword);
    }

    @BeforeEach
    void connect() throws Exception {
        var factory = new ConnectionFactory();
        factory.setUri(RABBIT.getAmqpUrl());
        connection = factory.newConnection();
        channel = connection.createChannel();
        channel.exchangeDeclare("domainEvents", "topic", true);
        channel.queueDeclare(QUEUE, true, false, false, null);
        channel.queueBind(QUEUE, "domainEvents", "transfer.completed");
        channel.queueDeclare("corebank360.deadLetters", true, false, false, null);
        waitUntil(this::theConsumerIsReady);
    }

    // Preguntar por una cola que no existe cierra el canal, por eso se usa uno aparte.
    private boolean theConsumerIsReady() {
        try {
            return connection.createChannel().consumerCount("corebank360.subsEvents") > 0;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    @AfterEach
    void deleteTheQueue() throws Exception {
        channel.queueDelete(QUEUE);
        connection.close();
    }

    @Test
    void theEventArrivesWithTheIdentifierStoredInOutbox() throws Exception {
        TransferCompleted event = saveEvent();

        waitUntil(() -> isPublished(event));

        JsonNode message = JsonMapper.shared().readTree(nextMessage().getBody());
        assertEquals(event.eventId().toString(), message.get("eventId").asString());
        assertEquals("transfer.completed", message.get("name").asString());
        assertEquals("80.00", message.get("data").get("amount").asString());
        assertNull(channel.basicGet(QUEUE, true));
    }

    @Test
    void eventsWaitWhileRabbitIsDownAndLeaveWhenItReturns() throws Exception {
        rabbit("stop_app");
        TransferCompleted event = saveEvent();
        Thread.sleep(5_000); // Más que el tiempo límite de envío: ya hubo al menos un intento fallido.
        assertTrue(isPending(event));

        rabbit("start_app");

        waitUntil(() -> isPublished(event));
        connection.close();
        connect();
        assertNotNull(nextMessage());
    }

    // RabbitMQ confirma un evento que ninguna cola recibe, y lo descarta. Marcarlo publicado sería perderlo.
    @Test
    void anEventThatNoQueueReceivesStaysPending() throws Exception {
        channel.queueUnbind(QUEUE, "domainEvents", "transfer.completed");
        channel.queueUnbind("corebank360.subsEvents", "domainEvents", "transfer.completed");
        TransferCompleted event = saveEvent();
        Thread.sleep(2_000);
        assertTrue(isPending(event));

        channel.queueBind("corebank360.subsEvents", "domainEvents", "transfer.completed");

        waitUntil(() -> isPublished(event));
    }

    @Test
    void theSameEventDeliveredTwiceLeavesOneAuditRecord() throws Exception {
        TransferCompleted event = saveEvent();
        waitUntil(() -> audited(event) == 1);

        GetResponse copy = nextMessage();
        for (int i = 0; i < 5; i++) {
            channel.basicPublish("domainEvents", "transfer.completed", copy.getProps(), copy.getBody());
        }
        // Un evento posterior ya auditado y la cola vacía muestran que las copias también pasaron.
        TransferCompleted later = saveEvent();
        waitUntil(() -> audited(later) == 1);
        waitUntil(() -> depthOf("corebank360.subsEvents") == 0);

        assertEquals(1, audited(event));
    }

    @Test
    void anEventThatAlwaysFailsWaitsInTheDeadLetterQueueUntilItIsSentAgain() throws Exception {
        channel.queuePurge("corebank360.deadLetters");
        owner.execute("REVOKE INSERT ON audit_record FROM corebank_api_role");
        TransferCompleted event = saveEvent();
        try {
            waitUntil(() -> depthOf("corebank360.deadLetters") == 1);
            assertEquals(0, count("processed_event WHERE event_id = ?", event));
        } finally {
            owner.execute("GRANT INSERT ON audit_record TO corebank_api_role");
        }
        GetResponse dead = channel.basicGet("corebank360.deadLetters", true);
        assertEquals(event.eventId().toString(),
                JsonMapper.shared().readTree(dead.getBody()).get("eventId").asString());

        republishEvent.republish(event.eventId()).block();

        waitUntil(() -> audited(event) == 1);
    }

    @Test
    void aMessageThatCannotBeReadIsKept() throws Exception {
        channel.queuePurge("corebank360.deadLetters");

        channel.basicPublish("domainEvents", "transfer.completed", null, "esto no es JSON".getBytes());

        waitUntil(() -> depthOf("corebank360.deadLetters") == 1);
    }

    @Test
    void theLibraryDoesNotReplaceTheToolsOfSpringBoot(@Autowired ApplicationContext context) {
        assertFalse(context.containsBean("defaultReactiveCommonsObjectMapper"));
        assertFalse(context.containsBean("defaultRabbitMeterRegistry"));
    }

    private TransferCompleted saveEvent() {
        var event = TransferCompleted.of(TransferId.next(), AccountId.next(), AccountId.next(),
                        Money.cop("80.00"), Instant.now());
        outbox.save(event).block();
        return event;
    }

    private static int audited(TransferCompleted event) {
        return count("audit_record WHERE event_id = ?", event);
    }

    private static int count(String from, TransferCompleted event) {
        return owner.queryForObject("SELECT count(*) FROM " + from, Integer.class, event.eventId());
    }

    private long depthOf(String queue) {
        try {
            return channel.messageCount(queue);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private GetResponse nextMessage() throws Exception {
        GetResponse message = channel.basicGet(QUEUE, true);
        assertNotNull(message, "La cola está vacía");
        return message;
    }

    private static void rabbit(String command) throws Exception {
        var result = RABBIT.execInContainer("rabbitmqctl", command);
        assertEquals(0, result.getExitCode(), result::getStderr);
    }

    private static boolean isPublished(TransferCompleted event) {
        return !isPending(event);
    }

    private static boolean isPending(TransferCompleted event) {
        UUID id = event.eventId();
        return owner.queryForObject("SELECT published_at IS NULL FROM outbox_event WHERE event_id = ?",
                Boolean.class, id);
    }

    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "La condición no se cumplió a tiempo");
            Thread.sleep(50);
        }
    }
}
