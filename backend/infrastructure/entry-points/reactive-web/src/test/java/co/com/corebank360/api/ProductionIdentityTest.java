package co.com.corebank360.api;

import static org.mockito.Mockito.verifyNoInteractions;

import co.com.corebank360.usecase.account.OpenAccountUseCase;
import co.com.corebank360.usecase.customer.RegisterCustomerUseCase;
import co.com.corebank360.usecase.transfer.ExecuteTransferUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Sin el perfil {@code local}, decir quién eres en una cabecera no sirve de nada. */
@WebFluxTest(properties = "cors.allowed-origins=http://localhost:4200")
@ContextConfiguration(classes = ApiTest.Api.class)
class ProductionIdentityTest {
    @Autowired
    private WebTestClient client;
    @MockitoBean
    private ExecuteTransferUseCase executeTransfer;
    @MockitoBean
    private OpenAccountUseCase openAccount;
    @MockitoBean
    private RegisterCustomerUseCase registerCustomer;

    @Test
    void theLocalHeaderIsIgnored() {
        client.post().uri("/api/v1/customers").header("X-Local-User", "ana")
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{}").exchange()
                .expectStatus().isUnauthorized();
        verifyNoInteractions(registerCustomer);
    }
}
