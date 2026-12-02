package com.fincore.risk.application;

import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.ports.AlertRepository;
import com.fincore.risk.domain.ports.AssessmentRepository;
import com.fincore.risk.domain.ports.ReportStoragePort;
import com.fincore.risk.domain.reports.DailyReport;
import com.fincore.risk.domain.reports.IndicatorCount;
import com.fincore.risk.domain.reports.PresignedReportUrl;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import com.fincore.risk.domain.shared.DomainException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Generates and serves pre-signed daily risk & alert summary reports. */
public class GenerateReportUseCase {

  public static final Duration PRESIGN_TTL = Duration.ofMinutes(15);

  private final AssessmentRepository assessmentRepository;
  private final AlertRepository alertRepository;
  private final ReportStoragePort reportStoragePort;
  private final Clock clock;

  public GenerateReportUseCase(
      AssessmentRepository assessmentRepository,
      AlertRepository alertRepository,
      ReportStoragePort reportStoragePort,
      Clock clock) {
    this.assessmentRepository = assessmentRepository;
    this.alertRepository = alertRepository;
    this.reportStoragePort = reportStoragePort;
    this.clock = clock;
  }

  public DailyReport generate(LocalDate date) {
    if (date == null) {
      throw DomainException.validation("date is required");
    }

    List<RiskAssessment> assessments = assessmentRepository.findByDate(date);
    List<Alert> alerts = alertRepository.findByDate(date);

    Map<RiskLevel, Integer> distribution = new EnumMap<>(RiskLevel.class);
    for (RiskLevel level : RiskLevel.values()) {
      distribution.put(level, 0);
    }
    Map<String, Integer> indicatorTallies = new HashMap<>();
    for (RiskAssessment assessment : assessments) {
      distribution.merge(assessment.level(), 1, Integer::sum);
      for (TriggeredIndicator indicator : assessment.indicators()) {
        indicatorTallies.merge(indicator.code().name(), 1, Integer::sum);
      }
    }

    int alertsClosed = (int) alerts.stream().filter(a -> a.status().isTerminal()).count();
    List<IndicatorCount> topIndicators =
        indicatorTallies.entrySet().stream()
            .sorted(
                Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
                    .reversed()
                    .thenComparing(Map.Entry::getKey))
            .map(e -> new IndicatorCount(e.getKey(), e.getValue()))
            .toList();

    DailyReport report =
        new DailyReport(
            date.toString(),
            date,
            assessments.size(),
            distribution,
            alerts.size(),
            alertsClosed,
            topIndicators,
            Instant.now(clock));

    reportStoragePort.storeReport(report);
    return report;
  }

  public PresignedReportUrl getDownloadUrl(String reportId) {
    if (reportId == null || reportId.isBlank()) {
      throw DomainException.validation("reportId is required");
    }
    return reportStoragePort
        .presignDownload(reportId, PRESIGN_TTL)
        .orElseThrow(() -> DomainException.notFound("Report not found: " + reportId));
  }
}
