package com.fincore.payments.outbox.domain;

import java.time.Instant;
import java.util.UUID;

public record OutboxEvent(
    long id,
    UUID eventId,
    String eventType,
    String payloadJson,
    OutboxStatus status,
    int attempts,
    Instant nextAttemptAt,
    Instant createdAt,
    Instant publishedAt) {}
