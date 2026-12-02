package com.fincore.risk.application;

import com.fincore.risk.domain.ai.AnalystQaAnswer;
import com.fincore.risk.domain.ai.AnalystQaInput;
import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.ports.AlertRepository;
import com.fincore.risk.domain.ports.AnalystQaPort;
import com.fincore.risk.domain.ports.AssessmentRepository;
import com.fincore.risk.domain.ports.RiskProfileRepository;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.shared.DomainException;
import java.util.Optional;
import java.util.UUID;

/** Read-only use case answering an analyst question grounded in sanitized alert context. */
public class AskAlertQuestionUseCase {

  public static final int MAX_QUESTION_LENGTH = 500;

  private final AlertRepository alertRepository;
  private final AssessmentRepository assessmentRepository;
  private final RiskProfileRepository riskProfileRepository;
  private final AnalystQaPort analystQaPort;

  public AskAlertQuestionUseCase(
      AlertRepository alertRepository,
      AssessmentRepository assessmentRepository,
      RiskProfileRepository riskProfileRepository,
      AnalystQaPort analystQaPort) {
    this.alertRepository = alertRepository;
    this.assessmentRepository = assessmentRepository;
    this.riskProfileRepository = riskProfileRepository;
    this.analystQaPort = analystQaPort;
  }

  public AnalystQaAnswer ask(UUID alertId, String rawQuestion) {
    if (alertId == null) {
      throw DomainException.validation("alertId is required");
    }
    if (rawQuestion == null || rawQuestion.isBlank()) {
      throw DomainException.validation("question is required");
    }
    String normalizedQuestion = rawQuestion.trim();
    if (normalizedQuestion.length() > MAX_QUESTION_LENGTH) {
      throw DomainException.validation(
          "question must be at most " + MAX_QUESTION_LENGTH + " characters");
    }

    Alert alert =
        alertRepository
            .findById(alertId)
            .orElseThrow(() -> DomainException.alertNotFound("Alert not found: " + alertId));

    Optional<RiskAssessment> assessment = assessmentRepository.findByTransferId(alert.transferId());
    Optional<BehaviorProfile> profile =
        riskProfileRepository.findByAccountId(alert.sourceAccountId().toString());

    AnalystQaInput input = AnalystQaInput.from(alert, assessment, profile, normalizedQuestion);
    return analystQaPort.answer(input);
  }
}
