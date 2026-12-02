package com.fincore.risk.domain.ports;

import com.fincore.risk.domain.scoring.RiskAssessment;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read port for persisted risk assessments. */
public interface AssessmentRepository {

  Optional<RiskAssessment> findByTransferId(UUID transferId);

  List<RiskAssessment> findByDate(LocalDate dateUtc);
}
