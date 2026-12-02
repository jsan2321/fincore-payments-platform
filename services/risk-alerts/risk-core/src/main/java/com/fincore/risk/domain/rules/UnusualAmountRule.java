package com.fincore.risk.domain.rules;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Triggers when history >= coldStartMinTransfers (default 5) and amount > max(mean + 3 * stddev, 3
 * * mean).
 */
public final class UnusualAmountRule implements RiskRule {

  private static final BigDecimal THREE = new BigDecimal("3");

  @Override
  public IndicatorCode indicatorCode() {
    return IndicatorCode.UNUSUAL_AMOUNT;
  }

  @Override
  public Optional<TriggeredIndicator> evaluate(
      TransferSignal transfer,
      BehaviorProfile priorProfile,
      Set<UUID> trustedDestinations,
      RiskConfig config) {
    if (priorProfile.transferCount() < config.coldStartMinTransfers()) {
      return Optional.empty();
    }
    BigDecimal mean = priorProfile.amountMean();
    BigDecimal stdDev = priorProfile.sampleStdDev();
    BigDecimal meanPlusThreeSigma = mean.add(THREE.multiply(stdDev));
    BigDecimal threeTimesMean = THREE.multiply(mean);
    BigDecimal threshold = meanPlusThreeSigma.max(threeTimesMean);

    if (transfer.amount().compareTo(threshold) > 0) {
      return Optional.of(
          new TriggeredIndicator(
              IndicatorCode.UNUSUAL_AMOUNT,
              config.weightUnusualAmount(),
              "Transfer exceeds historical baseline"));
    }
    return Optional.empty();
  }
}
