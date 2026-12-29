package co.com.corebank360.model.ledger;

import co.com.corebank360.model.shared.AccountId;

/** Dónde se contabiliza una línea: en el depósito de un cliente o en la cuenta interna de fondeo. */
public sealed interface LedgerAccountRef {
    record CustomerDeposit(AccountId accountId) implements LedgerAccountRef {
    }

    record Funding() implements LedgerAccountRef {
    }
}
