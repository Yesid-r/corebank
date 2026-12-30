package co.com.corebank360.usecase.account;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import co.com.corebank360.model.account.AccountNumber;
import co.com.corebank360.model.account.AccountSummary;
import co.com.corebank360.model.account.Recipient;
import co.com.corebank360.model.account.gateways.AccountRepository;
import co.com.corebank360.model.customer.Customer;
import co.com.corebank360.model.customer.gateways.CustomerRepository;
import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.CustomerId;
import co.com.corebank360.model.shared.ErrorCode;
import java.util.List;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class AccountQueriesTest {
    private final CustomerRepository customers = mock();
    private final AccountRepository accounts = mock();
    private final ListAccountsUseCase listAccounts = new ListAccountsUseCase(customers, accounts);
    private final FindRecipientUseCase findRecipient = new FindRecipientUseCase(accounts);

    @Test
    void anActiveCustomerSeesOnlyTheirAccounts() {
        AccountSummary summary = mock();
        when(accounts.findByCustomer(customer(true))).thenReturn(Flux.just(summary));

        assertEquals(List.of(summary), listAccounts.list("ana").collectList().block());
    }

    @Test
    void aBlockedCustomerSeesNothing() {
        customer(false);
        var request = listAccounts.list("ana").collectList();

        assertEquals(ErrorCode.CUSTOMER_NOT_OPERATIONAL,
                assertThrows(BusinessException.class, request::block).code());
    }

    @Test
    void someoneWhoIsNotACustomerYetHasNoAccounts() {
        when(customers.findByIdentitySubject("nadie")).thenReturn(Mono.empty());

        assertEquals(List.of(), listAccounts.list("nadie").collectList().block());
    }

    @Test
    void findsWhoOwnsAnAccountNumberWithoutRevealingTheFullName() {
        var account = AccountId.next();
        when(accounts.findRecipient(new AccountNumber("123456789012")))
                .thenReturn(Mono.just(Recipient.of(account, " Luis  Pérez ")));

        assertEquals(new Recipient(account, "L*** P***"), findRecipient.find("123456789012").block());
    }

    @Test
    void explainsAnUnknownOrMalformedNumber() {
        when(accounts.findRecipient(any())).thenReturn(Mono.empty());

        var unknown = findRecipient.find("123456789012");
        var malformed = findRecipient.find("12-34");
        assertEquals(ErrorCode.ACCOUNT_NOT_FOUND, assertThrows(BusinessException.class, unknown::block).code());
        assertEquals(ErrorCode.INVALID_QUERY, assertThrows(BusinessException.class, malformed::block).code());
    }

    private CustomerId customer(boolean active) {
        Customer customer = mock();
        var id = CustomerId.next();
        when(customer.id()).thenReturn(id);
        when(customer.isActive()).thenReturn(active);
        when(customers.findByIdentitySubject("ana")).thenReturn(Mono.just(customer));
        return id;
    }
}
