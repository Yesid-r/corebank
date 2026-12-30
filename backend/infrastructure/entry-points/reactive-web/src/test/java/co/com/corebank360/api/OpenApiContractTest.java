package co.com.corebank360.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.transfer.RejectionReason;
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
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;

/** Compara el contrato publicado con el código: si uno cambia sin el otro, falla. */
@WebFluxTest(properties = {"cors.allowed-origins=http://localhost:4200",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://127.0.0.1:1/llaves"})
@ContextConfiguration(classes = ApiTest.Api.class)
class OpenApiContractTest {
    private static final Set<String> COMMON_CODES =
            Set.of("INVALID_REQUEST", "UNAUTHENTICATED", "FORBIDDEN",
                    "IDENTITY_UNAVAILABLE", "NOT_FOUND", "INTERNAL_ERROR");

    @Autowired
    private WebTestClient client;
    @Autowired
    private RequestMappingHandlerMapping routes;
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

    private Map<String, Object> contract;

    @BeforeEach
    void downloadTheContractLikeAnyClient() {
        byte[] body = client.get().uri("/openapi.yaml").exchange().expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();
        contract = new Yaml().load(new String(body, java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    void describesExactlyTheOperationsThatExist() {
        Set<String> implemented = routes.getHandlerMethods().entrySet().stream()
                .filter(route -> route.getValue().getBeanType().getPackageName().startsWith("co.com.corebank360"))
                .flatMap(route -> route.getKey().getPatternsCondition().getPatterns().stream()
                        .flatMap(path -> route.getKey().getMethodsCondition().getMethods().stream()
                                .map(method -> method + " " + path.getPatternString())))
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> described = section(contract, "paths").entrySet().stream()
                .flatMap(path -> asMap(path.getValue()).keySet().stream()
                        .map(method -> method.toUpperCase(Locale.ROOT) + " " + path.getKey()))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(described, implemented);
        assertTrue(implemented.size() >= 3);
    }

    @Test
    void theBodiesHaveTheSameFields() {
        for (Class<?> body : List.of(CustomerController.CustomerRequest.class, CustomerController.CustomerResponse.class,
                AccountController.AccountRequest.class, AccountController.AccountResponse.class,
                AccountController.AccountSummaryResponse.class, AccountController.RecipientResponse.class,
                TransferController.TransferRequest.class, TransferController.TransferResponse.class,
                StatementController.BalanceResponse.class, StatementController.MovementsResponse.class,
                StatementController.MovementResponse.class, StatementController.HistoricalBalanceResponse.class,
                ReversalController.ReversalRequest.class, ReversalController.ReversalResponse.class,
                ReconciliationController.ReconciliationResponse.class, ReconciliationController.DifferenceResponse.class,
                ReconciliationController.ReviewRequest.class)) {
            Set<String> fields = Arrays.stream(body.getRecordComponents()).map(RecordComponent::getName)
                    .collect(Collectors.toSet());
            assertEquals(section(schema(body.getSimpleName()), "properties").keySet(), fields, body.getSimpleName());
        }
    }

    @Test
    void listsEveryErrorCode() {
        var expected = new TreeSet<>(COMMON_CODES);
        Arrays.stream(ErrorCode.values()).map(Enum::name).forEach(expected::add);
        Arrays.stream(RejectionReason.values()).map(Enum::name).forEach(expected::add);

        var code = section(section(schema("Problem"), "properties"), "code");
        assertEquals(expected, new TreeSet<>((List<?>) code.get("enum")));
    }

    private Map<String, Object> schema(String name) {
        return section(section(section(contract, "components"), "schemas"), name);
    }

    private static Map<String, Object> section(Map<String, Object> parent, String name) {
        return asMap(parent.get(name));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }
}
