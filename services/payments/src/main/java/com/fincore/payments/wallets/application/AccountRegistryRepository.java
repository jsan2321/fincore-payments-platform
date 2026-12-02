package com.fincore.payments.wallets.application;

import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRegistryRepository {

  boolean insertIfAbsent(
      UUID accountId,
      String accountNumber,
      String ownerId,
      String currency,
      AccountStatus status,
      long version);

  int updateStatusIfNewer(UUID accountId, AccountStatus newStatus, long version);

  int countByOwnerId(String ownerId);

  long nextAccountNumberSeq();

  Optional<AccountRegistryEntry> findById(UUID accountId);

  Optional<AccountRegistryEntry> findByAccountNumber(String accountNumber);

  List<AccountRegistryEntry> list(
      String ownerIdFilter, Instant cursorCreatedAt, UUID cursorId, int limit);
}
