package com.fincore.payments.idempotency.domain;

import java.time.Instant;
import java.util.UUID;

public record IdempotencyRecord(
    String caller,
    String idempotencyKey,
    String fingerprint,
    UUID transferId,
    int responseStatus,
    String responseBody,
    Instant createdAt) {}
