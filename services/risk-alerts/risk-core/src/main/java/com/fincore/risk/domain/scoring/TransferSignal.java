package com.fincore.risk.domain.scoring;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Internal domain representation of a completed money-movement event to evaluate. */
public record TransferSignal(
    UUID eventId,
    UUID transferId,
    String transferType,
    UUID sourceAccountId,
    String sourceOwnerId,
    UUID destinationAccountId,
    BigDecimal amount,
    String currency,
    Instant completedAt,
    String correlationId) {

  public boolean isDeposit() {
    return "DEPOSIT".equalsIgnoreCase(transferType);
  }
}
