package com.fincore.payments.outbox.domain;

import java.time.Instant;
import java.util.UUID;

/** Payload for {@code TransferCompleted} v1 (opaque identifiers only, SRS §5.3). */
public record TransferCompletedPayload(
    UUID transferId,
    String transferType,
    UUID sourceAccountId,
    String sourceOwnerId,
    UUID destinationAccountId,
    String amount,
    String currency,
    Instant completedAt) {}
