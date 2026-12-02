package com.fincore.risk.domain.ai;

import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskLevel;
import java.util.List;
import java.util.Optional;

/**
 * Strictly data-minimized allow-list DTO passed to {@code AnalystQaPort}. Contains zero IDs, zero
 * account numbers, zero exact amounts/timestamps, and zero transfer reference text.
 */
public record AnalystQaInput(
    String ruleSetVersion,
    int score,
    RiskLevel level,
    AlertStatus status,
    List<IndicatorSummary> indicators,
    String historicalTransferCountBucket,
    int knownDestinationsCount,
    int recentTimestampCount,
    String existingExplanationSummary,
    String question) {

  public AnalystQaInput {
    indicators = indicators == null ? List.of() : List.copyOf(indicators);
  }

  public static AnalystQaInput from(
      Alert alert,
      Optional<RiskAssessment> assessment,
      Optional<BehaviorProfile> profile,
      String question) {
    String ruleSetVersion = assessment.map(RiskAssessment::ruleSetVersion).orElse("v1");
    List<IndicatorSummary> indicators =
        assessment
            .map(
                ra ->
                    ra.indicators().stream()
                        .map(i -> new IndicatorSummary(i.code().name(), i.points(), i.detail()))
                        .toList())
            .orElse(List.of());

    String historyBucket =
        profile.map(p -> classifyHistoryBucket(p.transferCount())).orElse("UNKNOWN");
    int knownDestinations = profile.map(p -> p.knownDestinations().size()).orElse(0);
    int recentTimestamps = profile.map(p -> p.recentTimestamps().size()).orElse(0);
    String existingSummary =
        (alert.explanation() != null && alert.explanation().content() != null)
            ? alert.explanation().content().summary()
            : null;

    return new AnalystQaInput(
        ruleSetVersion,
        alert.score(),
        alert.level(),
        alert.status(),
        indicators,
        historyBucket,
        knownDestinations,
        recentTimestamps,
        existingSummary,
        question);
  }

  private static String classifyHistoryBucket(long transferCount) {
    if (transferCount < 5) {
      return "COLD_START_LT_5";
    }
    if (transferCount <= 20) {
      return "5_TO_20";
    }
    return "GT_20";
  }
}
