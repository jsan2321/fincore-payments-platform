package com.fincore.risk.domain.rules;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.time.ZoneId;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Triggers when completedAt falls within 00:00..04:59 America/Lima local time. */
public final class OddHoursRule implements RiskRule {

  public static final ZoneId LIMA_ZONE = ZoneId.of("America/Lima");

  @Override
  public IndicatorCode indicatorCode() {
    return IndicatorCode.ODD_HOURS;
  }

  @Override
  public Optional<TriggeredIndicator> evaluate(
      TransferSignal transfer,
      BehaviorProfile priorProfile,
      Set<UUID> trustedDestinations,
      RiskConfig config) {
    int localHour = transfer.completedAt().atZone(LIMA_ZONE).getHour();
    if (localHour >= config.oddHoursStartInclusive()
        && localHour <= config.oddHoursEndInclusive()) {
      return Optional.of(
          new TriggeredIndicator(
              IndicatorCode.ODD_HOURS,
              config.weightOddHours(),
              "Completed during off-peak local hours (00:00-04:59 America/Lima)"));
    }
    return Optional.empty();
  }
}
