package com.fincore.risk.domain.alerts;

import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskLevel;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Alert entity created when a transfer meets or exceeds the configured alert threshold. */
public record Alert(
    UUID alertId,
    UUID transferId,
    UUID sourceAccountId,
    int score,
    RiskLevel level,
    AlertStatus status,
    long version,
    AlertExplanation explanation,
    List<AlertStatusHistoryEntry> statusHistory,
    Instant createdAt,
    Instant updatedAt,
    String correlationId) {

  public Alert {
    statusHistory = statusHistory == null ? List.of() : List.copyOf(statusHistory);
  }

  public static Alert openForAssessment(RiskAssessment assessment, Instant now) {
    return new Alert(
        UUID.randomUUID(),
        assessment.transferId(),
        assessment.sourceAccountId(),
        assessment.score(),
        assessment.level(),
        AlertStatus.OPEN,
        1L,
        AlertExplanation.pending(),
        List.of(),
        now,
        now,
        assessment.correlationId());
  }
}
