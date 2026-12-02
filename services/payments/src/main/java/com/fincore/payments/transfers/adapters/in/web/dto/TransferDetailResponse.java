package com.fincore.payments.transfers.adapters.in.web.dto;

import com.fincore.payments.shared.domain.Money;
import com.fincore.payments.transfers.domain.Transfer;
import java.time.Instant;
import java.util.UUID;

public record TransferDetailResponse(
    UUID transferId,
    String type,
    UUID sourceAccountId,
    UUID destinationAccountId,
    String amount,
    String currency,
    String status,
    String reference,
    String correlationId,
    Instant createdAt) {

  public static TransferDetailResponse from(Transfer t) {
    return new TransferDetailResponse(
        t.id(),
        t.type().name(),
        t.sourceAccountId(),
        t.destinationAccountId(),
        Money.format(t.amount()),
        t.currency().name(),
        t.status().name(),
        t.reference(),
        t.correlationId(),
        t.createdAt());
  }
}
