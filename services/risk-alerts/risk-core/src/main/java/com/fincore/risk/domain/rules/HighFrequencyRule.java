package com.fincore.risk.domain.rules;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Triggers when at least highFrequencyCount transfers (including current) occur in the trailing
 * highFrequencyWindowMinutes window.
 */
public final class HighFrequencyRule implements RiskRule {

  @Override
  public IndicatorCode indicatorCode() {
    return IndicatorCode.HIGH_FREQUENCY;
  }

  @Override
  public Optional<TriggeredIndicator> evaluate(
      TransferSignal transfer,
      BehaviorProfile priorProfile,
      Set<UUID> trustedDestinations,
      RiskConfig config) {
    Instant end = transfer.completedAt();
    Instant start = end.minus(config.highFrequencyWindowMinutes(), ChronoUnit.MINUTES);
    long priorInWindow =
        priorProfile.recentTimestamps().stream()
            .filter(ts -> !ts.isBefore(start) && !ts.isAfter(end))
            .count();

    if (priorInWindow + 1 >= config.highFrequencyCount()) {
      return Optional.of(
          new TriggeredIndicator(
              IndicatorCode.HIGH_FREQUENCY,
              config.weightHighFrequency(),
              "Burst of transfers within 10-minute window"));
    }
    return Optional.empty();
  }
}
