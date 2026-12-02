package com.fincore.risk.domain.scoring;

import java.math.BigDecimal;

/** Externalized deterministic rule-engine configuration with v1 defaults. */
public record RiskConfig(
    String ruleSetVersion,
    int weightUnusualAmount,
    int weightLargeAmount,
    int weightHighFrequency,
    int weightNewBeneficiary,
    int weightOddHours,
    BigDecimal largeAmountThreshold,
    int coldStartMinTransfers,
    int highFrequencyCount,
    int highFrequencyWindowMinutes,
    int oddHoursStartInclusive,
    int oddHoursEndInclusive,
    int levelMediumMin,
    int levelHighMin,
    int alertThreshold) {

  public static RiskConfig defaults() {
    return new RiskConfig(
        "v1", 40, 20, 25, 15, 10, new BigDecimal("10000.00"), 5, 5, 10, 0, 4, 40, 70, 70);
  }
}
