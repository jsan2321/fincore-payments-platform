package com.fincore.risk.domain.reports;

import com.fincore.risk.domain.scoring.RiskLevel;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Daily summary report stored as JSON in S3. */
public record DailyReport(
    String reportId,
    LocalDate date,
    int transfersAssessed,
    Map<RiskLevel, Integer> levelDistribution,
    int alertsOpened,
    int alertsClosed,
    List<IndicatorCount> topIndicators,
    Instant generatedAt) {

  public DailyReport {
    levelDistribution = levelDistribution == null ? Map.of() : Map.copyOf(levelDistribution);
    topIndicators = topIndicators == null ? List.of() : List.copyOf(topIndicators);
  }
}
