package com.fincore.risk.domain.scoring;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Persisted deterministic assessment for one completed transfer. */
public record RiskAssessment(
    UUID transferId,
    UUID eventId,
    UUID sourceAccountId,
    int score,
    RiskLevel level,
    List<TriggeredIndicator> indicators,
    String ruleSetVersion,
    Instant assessedAt,
    String correlationId) {

  public RiskAssessment {
    indicators = indicators == null ? List.of() : List.copyOf(indicators);
  }
}
