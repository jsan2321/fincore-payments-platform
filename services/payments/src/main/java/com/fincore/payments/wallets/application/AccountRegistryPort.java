package com.fincore.payments.wallets.application;

import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port separating the MVP {@code accounts} module (and Phase 4 SQS consumer) from Payments
 * persistence internals.
 */
public interface AccountRegistryPort {

  void applyAccountOpened(
      UUID eventId,
      UUID accountId,
      String accountNumber,
      String ownerId,
      String currency,
      AccountStatus status,
      long version);

  void applyAccountStatusChanged(
      UUID eventId, UUID accountId, AccountStatus newStatus, long version);

  int countCustomerAccounts(String ownerId);

  String nextAccountNumber();

  Optional<AccountRegistryEntry> findAccountById(UUID accountId);

  Optional<AccountRegistryEntry> findAccountByNumber(String accountNumber);

  List<AccountRegistryEntry> listAccounts(
      String ownerIdFilter, Instant cursorCreatedAt, UUID cursorId, int limit);
}
