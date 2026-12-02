package com.fincore.payments.wallets.application;

import com.fincore.payments.shared.domain.Currency;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Read-only wallet view combining registry metadata and materialized balance. */
public record WalletView(
    UUID accountId,
    String accountNumber,
    BigDecimal balance,
    Currency currency,
    Instant updatedAt) {}
