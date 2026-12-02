package com.fincore.risk.domain.rules;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Triggers when destination account is neither in historical known set nor trusted set. */
public final class NewBeneficiaryRule implements RiskRule {

  @Override
  public IndicatorCode indicatorCode() {
    return IndicatorCode.NEW_BENEFICIARY;
  }

  @Override
  public Optional<TriggeredIndicator> evaluate(
      TransferSignal transfer,
      BehaviorProfile priorProfile,
      Set<UUID> trustedDestinations,
      RiskConfig config) {
    UUID destination = transfer.destinationAccountId();
    boolean known = priorProfile.knownDestinations().contains(destination);
    boolean trusted = trustedDestinations != null && trustedDestinations.contains(destination);
    if (!known && !trusted) {
      return Optional.of(
          new TriggeredIndicator(
              IndicatorCode.NEW_BENEFICIARY,
              config.weightNewBeneficiary(),
              "First transfer to this destination account"));
    }
    return Optional.empty();
  }
}
