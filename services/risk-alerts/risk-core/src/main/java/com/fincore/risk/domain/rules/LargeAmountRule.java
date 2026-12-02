package com.fincore.risk.domain.rules;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Triggers when transfer amount >= configured largeAmountThreshold (default 10000.00 PEN). */
public final class LargeAmountRule implements RiskRule {

  @Override
  public IndicatorCode indicatorCode() {
    return IndicatorCode.LARGE_AMOUNT;
  }

  @Override
  public Optional<TriggeredIndicator> evaluate(
      TransferSignal transfer,
      BehaviorProfile priorProfile,
      Set<UUID> trustedDestinations,
      RiskConfig config) {
    if (transfer.amount().compareTo(config.largeAmountThreshold()) >= 0) {
      return Optional.of(
          new TriggeredIndicator(
              IndicatorCode.LARGE_AMOUNT,
              config.weightLargeAmount(),
              "Amount meets or exceeds large-transfer threshold"));
    }
    return Optional.empty();
  }
}
