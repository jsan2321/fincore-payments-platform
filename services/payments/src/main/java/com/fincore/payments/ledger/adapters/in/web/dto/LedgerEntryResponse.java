package com.fincore.payments.ledger.adapters.in.web.dto;

import com.fincore.payments.ledger.domain.LedgerEntry;
import com.fincore.payments.shared.domain.Money;
import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(
    UUID entryId,
    UUID transferId,
    String direction,
    String amount,
    String currency,
    Instant createdAt) {

  public static LedgerEntryResponse from(LedgerEntry entry) {
    return new LedgerEntryResponse(
        entry.id(),
        entry.transferId(),
        entry.direction().name(),
        Money.format(entry.amount()),
        "PEN",
        entry.createdAt());
  }
}
