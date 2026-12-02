package com.fincore.risk.domain.rules;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Deterministic scoring engine evaluating pre-transfer {@link BehaviorProfile} state against rule
 * set v1 with injected {@link Clock}.
 */
public final class RiskScoringEngine {

  private final List<RiskRule> rules;
  private final RiskConfig config;
  private final Clock clock;

  public RiskScoringEngine(RiskConfig config, Clock clock) {
    this(
        List.of(
            new UnusualAmountRule(),
            new LargeAmountRule(),
            new HighFrequencyRule(),
            new NewBeneficiaryRule(),
            new OddHoursRule()),
        config,
        clock);
  }

  public RiskScoringEngine(List<RiskRule> rules, RiskConfig config, Clock clock) {
    this.rules = List.copyOf(rules);
    this.config = config;
    this.clock = clock;
  }

  public RiskConfig config() {
    return config;
  }

  public RiskAssessment evaluate(
      TransferSignal transfer, BehaviorProfile priorProfile, Set<UUID> trustedDestinations) {
    List<TriggeredIndicator> indicators =
        rules.stream()
            .map(rule -> rule.evaluate(transfer, priorProfile, trustedDestinations, config))
            .flatMap(Optional::stream)
            .toList();

    int rawScore = indicators.stream().mapToInt(TriggeredIndicator::points).sum();
    int cappedScore = Math.min(100, rawScore);
    RiskLevel level = RiskLevel.fromScore(cappedScore, config);

    return new RiskAssessment(
        transfer.transferId(),
        transfer.eventId(),
        transfer.sourceAccountId(),
        cappedScore,
        level,
        indicators,
        config.ruleSetVersion(),
        Instant.now(clock),
        transfer.correlationId());
  }
}
