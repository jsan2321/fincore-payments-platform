package com.fincore.risk.domain.rules;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Deterministic, side-effect-free scoring rule evaluated on pre-transfer profile state. */
public interface RiskRule {

  IndicatorCode indicatorCode();

  Optional<TriggeredIndicator> evaluate(
      TransferSignal transfer,
      BehaviorProfile priorProfile,
      Set<UUID> trustedDestinations,
      RiskConfig config);
}
