package com.fincore.payments.ledger.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Immutable double-entry ledger row. */
public record LedgerEntry(
    UUID id,
    UUID transferId,
    UUID accountId,
    EntryDirection direction,
    BigDecimal amount,
    Instant createdAt) {}
