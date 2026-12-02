package com.fincore.risk.application;

import com.fincore.risk.domain.ports.AssessmentRepository;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.shared.DomainException;
import java.util.UUID;

/** Read use case for risk assessments by transfer ID. */
public class GetAssessmentUseCase {

  private final AssessmentRepository assessmentRepository;

  public GetAssessmentUseCase(AssessmentRepository assessmentRepository) {
    this.assessmentRepository = assessmentRepository;
  }

  public RiskAssessment getByTransferId(UUID transferId) {
    return assessmentRepository
        .findByTransferId(transferId)
        .orElseThrow(
            () ->
                DomainException.notFound(
                    "Risk assessment not found for transferId: " + transferId));
  }
}
