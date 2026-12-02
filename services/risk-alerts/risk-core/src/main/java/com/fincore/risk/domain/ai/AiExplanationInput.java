package com.fincore.risk.domain.ai;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.scoring.TransferSignal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Strictly data-minimized allow-list DTO passed to {@code AiExplainer}. Contains zero IDs, zero
 * account numbers, zero exact amounts/timestamps, and zero reference text.
 */
public record AiExplanationInput(
    String ruleSetVersion,
    int score,
    RiskLevel level,
    List<String> indicators,
    Double amountToMeanRatio,
    String amountBucket,
    int recentTransferCount10m,
    String timeOfDayBucket,
    String historicalTransferCountBucket) {

  public AiExplanationInput {
    indicators = indicators == null ? List.of() : List.copyOf(indicators);
  }

  public static AiExplanationInput from(
      TransferSignal signal,
      BehaviorProfile priorProfile,
      RiskAssessment assessment,
      RiskConfig config,
      ZoneId limaZone) {
    Double ratio = null;
    if (priorProfile.transferCount() >= config.coldStartMinTransfers()
        && priorProfile.amountMean().compareTo(BigDecimal.ZERO) > 0) {
      ratio =
          signal.amount().divide(priorProfile.amountMean(), 1, RoundingMode.HALF_UP).doubleValue();
    }

    Instant windowStart =
        signal.completedAt().minus(config.highFrequencyWindowMinutes(), ChronoUnit.MINUTES);
    int inWindow =
        (int)
                priorProfile.recentTimestamps().stream()
                    .filter(ts -> !ts.isBefore(windowStart) && !ts.isAfter(signal.completedAt()))
                    .count()
            + 1;

    int hour = signal.completedAt().atZone(limaZone).getHour();

    return new AiExplanationInput(
        assessment.ruleSetVersion(),
        assessment.score(),
        assessment.level(),
        assessment.indicators().stream().map(ind -> ind.code().name()).toList(),
        ratio,
        classifyAmountBucket(signal.amount()),
        inWindow,
        classifyTimeBucket(hour),
        classifyHistoryBucket(priorProfile.transferCount()));
  }

  private static String classifyAmountBucket(BigDecimal amount) {
    if (amount.compareTo(new BigDecimal("1000.00")) < 0) {
      return "BELOW_1K";
    }
    if (amount.compareTo(new BigDecimal("10000.00")) < 0) {
      return "1K_TO_10K";
    }
    return "10K_PLUS";
  }

  private static String classifyTimeBucket(int limaHour) {
    if (limaHour < 5) {
      return "LATE_NIGHT_00_05";
    }
    if (limaHour < 12) {
      return "MORNING_05_12";
    }
    if (limaHour < 18) {
      return "AFTERNOON_12_18";
    }
    return "EVENING_18_24";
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
