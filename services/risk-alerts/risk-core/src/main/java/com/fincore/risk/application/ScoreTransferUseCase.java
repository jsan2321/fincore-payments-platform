package com.fincore.risk.application;

import com.fincore.risk.domain.ai.AiExplanationInput;
import com.fincore.risk.domain.ai.ExplanationResult;
import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertExplanation;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.ports.AiExplainer;
import com.fincore.risk.domain.ports.AlertRepository;
import com.fincore.risk.domain.ports.RiskProfileRepository;
import com.fincore.risk.domain.ports.RiskTransactionPort;
import com.fincore.risk.domain.ports.TrustedBeneficiaryRepository;
import com.fincore.risk.domain.rules.OddHoursRule;
import com.fincore.risk.domain.rules.RiskScoringEngine;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.TransferSignal;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Orchestrates deterministic risk scoring, atomic DynamoDB commitment, and non-blocking AI alert
 * explanation.
 */
public class ScoreTransferUseCase {

  private static final Logger log = LoggerFactory.getLogger(ScoreTransferUseCase.class);

  private final RiskScoringEngine scoringEngine;
  private final RiskProfileRepository profileRepository;
  private final TrustedBeneficiaryRepository trustedBeneficiaryRepository;
  private final RiskTransactionPort transactionPort;
  private final AlertRepository alertRepository;
  private final AiExplainer aiExplainer;
  private final Clock clock;

  public ScoreTransferUseCase(
      RiskScoringEngine scoringEngine,
      RiskProfileRepository profileRepository,
      TrustedBeneficiaryRepository trustedBeneficiaryRepository,
      RiskTransactionPort transactionPort,
      AlertRepository alertRepository,
      AiExplainer aiExplainer,
      Clock clock) {
    this.scoringEngine = scoringEngine;
    this.profileRepository = profileRepository;
    this.trustedBeneficiaryRepository = trustedBeneficiaryRepository;
    this.transactionPort = transactionPort;
    this.alertRepository = alertRepository;
    this.aiExplainer = aiExplainer;
    this.clock = clock;
  }

  public Optional<RiskAssessment> score(TransferSignal signal) {
    Instant now = Instant.now(clock);
    if (signal.isDeposit()) {
      boolean marked = transactionPort.markDepositProcessed(signal.eventId(), now);
      if (!marked) {
        log.info("Duplicate deposit eventId={} ignored cleanly", signal.eventId());
      } else {
        log.info("Skipped scoring for DEPOSIT transferId={}", signal.transferId());
      }
      return Optional.empty();
    }

    String accountId = signal.sourceAccountId().toString();
    BehaviorProfile priorProfile =
        profileRepository
            .findByAccountId(accountId)
            .orElseGet(() -> BehaviorProfile.empty(accountId));

    Set<UUID> trustedDestinations =
        trustedBeneficiaryRepository.findTrustedDestinations(signal.sourceOwnerId());
    RiskAssessment assessment = scoringEngine.evaluate(signal, priorProfile, trustedDestinations);
    BehaviorProfile updatedProfile =
        priorProfile.applyTransfer(
            signal.destinationAccountId(), signal.amount(), signal.completedAt());

    Optional<Alert> alertOpt =
        assessment.score() >= scoringEngine.config().alertThreshold()
            ? Optional.of(Alert.openForAssessment(assessment, now))
            : Optional.empty();

    boolean committed =
        transactionPort.commitAssessment(
            signal.eventId(), now, priorProfile.version(), updatedProfile, assessment, alertOpt);

    if (!committed) {
      log.info("Duplicate transfer eventId={} detected; skipping", signal.eventId());
      return Optional.empty();
    }

    log.info(
        "metric=fincore.risk.assessed transferId={} score={} level={} ruleSetVersion={}",
        assessment.transferId(),
        assessment.score(),
        assessment.level(),
        assessment.ruleSetVersion());

    alertOpt.ifPresent(
        alert -> {
          log.info(
              "metric=fincore.alerts.created alertId={} level={} score={}",
              alert.alertId(),
              alert.level(),
              alert.score());
          attachExplanationSafely(signal, priorProfile, assessment, alert);
        });

    return Optional.of(assessment);
  }

  private void attachExplanationSafely(
      TransferSignal signal, BehaviorProfile priorProfile, RiskAssessment assessment, Alert alert) {
    try {
      AiExplanationInput input =
          AiExplanationInput.from(
              signal, priorProfile, assessment, scoringEngine.config(), OddHoursRule.LIMA_ZONE);
      ExplanationResult result = aiExplainer.explain(input);
      Instant generatedAt = Instant.now(clock);
      AlertExplanation explanation =
          new AlertExplanation(
              result.status(),
              result.source(),
              result.source() == ExplanationSource.BEDROCK,
              result.promptVersion(),
              result.modelId(),
              generatedAt,
              result.content());
      alertRepository.attachExplanation(alert.alertId(), explanation, generatedAt);
    } catch (RuntimeException ex) {
      log.warn(
          "metric=fincore.ai.explanation.failure alertId={} correlationId={}",
          alert.alertId(),
          signal.correlationId(),
          ex);
    }
  }
}
