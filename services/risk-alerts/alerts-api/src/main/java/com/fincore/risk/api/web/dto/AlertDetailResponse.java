package com.fincore.risk.api.web.dto;

import com.fincore.risk.application.AlertWithAssessment;
import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertExplanation;
import com.fincore.risk.domain.alerts.AlertStatusHistoryEntry;
import com.fincore.risk.domain.scoring.RiskAssessment;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Detailed alert response returned by {@code GET /v1/alerts/{id}}. */
public record AlertDetailResponse(
    UUID alertId,
    UUID transferId,
    UUID sourceAccountId,
    int score,
    String level,
    String status,
    long version,
    AssessmentSummary assessment,
    AlertExplanation explanation,
    List<AlertStatusHistoryEntry> statusHistory,
    Instant createdAt,
    Instant updatedAt) {

  public static AlertDetailResponse from(AlertWithAssessment bundle) {
    Alert alert = bundle.alert();
    AssessmentSummary assessmentSummary =
        bundle.assessment().map(AlertDetailResponse::toAssessmentSummary).orElse(null);
    return new AlertDetailResponse(
        alert.alertId(),
        alert.transferId(),
        alert.sourceAccountId(),
        alert.score(),
        alert.level().name(),
        alert.status().name(),
        alert.version(),
        assessmentSummary,
        alert.explanation(),
        alert.statusHistory(),
        alert.createdAt(),
        alert.updatedAt());
  }

  private static AssessmentSummary toAssessmentSummary(RiskAssessment ra) {
    return new AssessmentSummary(
        ra.ruleSetVersion(),
        ra.indicators().stream()
            .map(i -> new IndicatorView(i.code().name(), i.points(), i.detail()))
            .toList(),
        ra.assessedAt());
  }
}
