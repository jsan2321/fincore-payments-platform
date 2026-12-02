package com.fincore.payments.accounts.adapters.in.web.dto;

import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import java.time.Instant;
import java.util.UUID;

public record AccountResponse(
    UUID accountId,
    String accountNumber,
    String ownerId,
    String currency,
    String status,
    long version,
    Instant createdAt) {

  public static AccountResponse from(AccountRegistryEntry entry) {
    return new AccountResponse(
        entry.accountId(),
        entry.accountNumber(),
        entry.ownerId(),
        entry.currency().name(),
        entry.status().name(),
        entry.registryVersion(),
        entry.createdAt());
  }
}
