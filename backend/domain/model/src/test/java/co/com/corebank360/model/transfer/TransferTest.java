package co.com.corebank360.model.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import co.com.corebank360.model.shared.AccountId;
import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;
import co.com.corebank360.model.shared.Money;
import co.com.corebank360.model.shared.TransferId;
import java.time.Instant;
import java.util.Currency;
import org.junit.jupiter.api.Test;

class TransferTest {
    private static final AccountId ANA = AccountId.next();
    private static final AccountId LUIS = AccountId.next();

    @Test
    void orderNeedsTwoDifferentAccounts() {
        assertInvalid(ANA, ANA, Money.cop("10"));
    }

    @Test
    void orderNeedsAPositiveAmount() {
        assertInvalid(ANA, LUIS, Money.cop("0"));
    }

    @Test
    void orderOnlyAcceptsCop() {
        assertInvalid(ANA, LUIS, new Money(java.math.BigDecimal.TEN, Currency.getInstance("USD")));
    }

    @Test
    void onlyARejectedTransferHasAReason() {
        var order = new TransferOrder(ANA, LUIS, Money.cop("10"));
        var id = TransferId.next();
        var now = Instant.now();
        assertThrows(IllegalArgumentException.class,
                () -> new Transfer(id, order, TransferStatus.REJECTED, null, now));
        assertThrows(IllegalArgumentException.class,
                () -> new Transfer(id, order, TransferStatus.COMPLETED, RejectionReason.INSUFFICIENT_FUNDS, now));
    }

    private static void assertInvalid(AccountId source, AccountId destination, Money amount) {
        var error = assertThrows(BusinessException.class, () -> new TransferOrder(source, destination, amount));
        assertEquals(ErrorCode.INVALID_TRANSFER, error.code());
    }
}
