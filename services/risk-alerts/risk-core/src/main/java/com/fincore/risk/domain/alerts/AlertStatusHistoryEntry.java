package com.fincore.risk.domain.alerts;

import java.time.Instant;

/** Audit trail entry appended whenever an analyst transitions an alert status. */
public record AlertStatusHistoryEntry(
    AlertStatus from, AlertStatus to, String actor, String note, Instant at) {}
