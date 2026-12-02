package com.fincore.payments.outbox.domain;

import java.time.Instant;
import java.util.UUID;

/** Canonical FinCore cross-service event envelope (SRS §3.2). */
public record EventEnvelope<T>(
    UUID eventId,
    String eventType,
    int eventVersion,
    Instant occurredAt,
    String correlationId,
    String producer,
    T payload) {}
