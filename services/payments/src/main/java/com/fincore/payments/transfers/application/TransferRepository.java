package com.fincore.payments.transfers.application;

import com.fincore.payments.transfers.domain.Transfer;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransferRepository {

  void insert(Transfer transfer);

  Optional<Transfer> findById(UUID transferId);

  List<Transfer> findFiltered(
      String callerOwnerFilter,
      UUID accountIdFilter,
      Instant from,
      Instant to,
      Instant cursorCreatedAt,
      UUID cursorId,
      int limit);
}
