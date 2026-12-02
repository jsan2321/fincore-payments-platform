package com.fincore.payments.ledger.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface LedgerPort {

  void recordDoubleEntry(
      UUID transferId,
      UUID sourceAccountId,
      UUID destinationAccountId,
      BigDecimal amount,
      Instant createdAt);
}
