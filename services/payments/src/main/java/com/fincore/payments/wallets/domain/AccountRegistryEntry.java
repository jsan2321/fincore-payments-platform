package com.fincore.payments.wallets.domain;

import com.fincore.payments.shared.domain.Currency;
import java.time.Instant;
import java.util.UUID;

/** Local projection of account state owned by Payments (FR-PAY-001, FR-PAY-002). */
public record AccountRegistryEntry(
    UUID accountId,
    String accountNumber,
    String ownerId,
    Currency currency,
    AccountStatus status,
    long registryVersion,
    Instant createdAt,
    Instant updatedAt) {

  public boolean isActive() {
    return status == AccountStatus.ACTIVE;
  }

  public boolean isOwnedBy(String callerSub) {
    return ownerId.equals(callerSub);
  }
}
