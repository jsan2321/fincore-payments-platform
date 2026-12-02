package com.fincore.payments.ledger.application;

import com.fincore.payments.ledger.domain.LedgerEntry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface LedgerRepository {

  void insertDoubleEntry(
      UUID transferId,
      UUID sourceAccountId,
      UUID destinationAccountId,
      BigDecimal amount,
      Instant createdAt);

  List<LedgerEntry> findByAccount(
      UUID accountId, Instant cursorCreatedAt, UUID cursorId, int limit);
}
