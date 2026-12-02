package com.fincore.risk.application;

import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertPage;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.alerts.AlertStatusHistoryEntry;
import com.fincore.risk.domain.ports.AlertRepository;
import com.fincore.risk.domain.ports.AssessmentRepository;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.shared.DomainException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Query and analyst lifecycle workflow for alerts. */
public class ReviewAlertUseCase {

  private final AlertRepository alertRepository;
  private final AssessmentRepository assessmentRepository;
  private final Clock clock;

  public ReviewAlertUseCase(
      AlertRepository alertRepository, AssessmentRepository assessmentRepository, Clock clock) {
    this.alertRepository = alertRepository;
    this.assessmentRepository = assessmentRepository;
    this.clock = clock;
  }

  public AlertPage listAlerts(
      AlertStatus status, Optional<RiskLevel> levelFilter, String cursor, int limit) {
    AlertStatus effectiveStatus = status == null ? AlertStatus.OPEN : status;
    return alertRepository.listByStatus(effectiveStatus, levelFilter, cursor, limit);
  }

  public AlertWithAssessment getAlert(UUID alertId) {
    Alert alert =
        alertRepository
            .findById(alertId)
            .orElseThrow(() -> DomainException.alertNotFound("Alert not found: " + alertId));
    Optional<RiskAssessment> assessment = assessmentRepository.findByTransferId(alert.transferId());
    return new AlertWithAssessment(alert, assessment);
  }

  public Alert transition(
      UUID alertId, AlertStatus targetStatus, String note, Long expectedVersion, String actor) {
    if (targetStatus == null) {
      throw DomainException.validation("status is required");
    }
    if (expectedVersion == null || expectedVersion < 1) {
      throw DomainException.validation("expectedVersion must be >= 1");
    }
    if (targetStatus.isTerminal() && (note == null || note.isBlank())) {
      throw DomainException.validation(
          "An analyst note is required when transitioning to " + targetStatus);
    }

    Alert current =
        alertRepository
            .findById(alertId)
            .orElseThrow(() -> DomainException.alertNotFound("Alert not found: " + alertId));

    if (!current.status().canTransitionTo(targetStatus)) {
      throw DomainException.invalidTransition(
          "Cannot transition alert from " + current.status() + " to " + targetStatus);
    }
    if (current.version() != expectedVersion) {
      throw DomainException.versionConflict(
          "Alert version mismatch: expected " + expectedVersion + " but was " + current.version());
    }

    AlertStatusHistoryEntry entry =
        new AlertStatusHistoryEntry(
            current.status(),
            targetStatus,
            actor,
            note == null ? "" : note.trim(),
            Instant.now(clock));

    return alertRepository.transitionStatus(
        alertId, current.status(), targetStatus, expectedVersion, entry);
  }
}
