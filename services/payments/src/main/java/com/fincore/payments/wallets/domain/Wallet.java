package com.fincore.payments.wallets.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Materialized wallet balance (FR-PAY-032, FR-PAY-033). */
public record Wallet(UUID accountId, BigDecimal balance, WalletType type, Instant updatedAt) {

  public boolean isSystem() {
    return type == WalletType.SYSTEM;
  }

  public boolean hasSufficientFunds(BigDecimal amount) {
    return isSystem() || balance.compareTo(amount) >= 0;
  }
}
