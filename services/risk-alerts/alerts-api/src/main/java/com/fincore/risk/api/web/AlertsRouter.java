package com.fincore.risk.api.web;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.fincore.risk.api.security.CallerIdentity;
import com.fincore.risk.api.security.TokenAuthenticator;
import com.fincore.risk.api.web.dto.AlertDetailResponse;
import com.fincore.risk.api.web.dto.AskAlertRequest;
import com.fincore.risk.api.web.dto.AskAlertResponse;
import com.fincore.risk.api.web.dto.GenerateReportRequest;
import com.fincore.risk.api.web.dto.TransitionAlertRequest;
import com.fincore.risk.application.AlertWithAssessment;
import com.fincore.risk.application.AskAlertQuestionUseCase;
import com.fincore.risk.application.GenerateReportUseCase;
import com.fincore.risk.application.GetAssessmentUseCase;
import com.fincore.risk.application.ReviewAlertUseCase;
import com.fincore.risk.domain.ai.AnalystQaAnswer;
import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertPage;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.reports.DailyReport;
import com.fincore.risk.domain.reports.PresignedReportUrl;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.shared.DomainException;
import java.io.IOException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Dispatches authenticated API Gateway requests to Risk &amp; Alerts application use cases. */
public final class AlertsRouter {

  private static final Pattern ALERT_ID_PATH = Pattern.compile("^/v1/alerts/([^/]+)$");
  private static final Pattern ALERT_ASK_PATH = Pattern.compile("^/v1/alerts/([^/]+)/ask$");
  private static final Pattern ASSESSMENT_PATH = Pattern.compile("^/v1/risk/assessments/([^/]+)$");
  private static final Pattern REPORT_ID_PATH = Pattern.compile("^/v1/reports/([^/]+)$");

  private final TokenAuthenticator authenticator;
  private final ReviewAlertUseCase reviewAlertUseCase;
  private final AskAlertQuestionUseCase askAlertQuestionUseCase;
  private final GetAssessmentUseCase getAssessmentUseCase;
  private final GenerateReportUseCase generateReportUseCase;
  private final HttpRequestSupport http;

  public AlertsRouter(
      TokenAuthenticator authenticator,
      ReviewAlertUseCase reviewAlertUseCase,
      AskAlertQuestionUseCase askAlertQuestionUseCase,
      GetAssessmentUseCase getAssessmentUseCase,
      GenerateReportUseCase generateReportUseCase,
      HttpRequestSupport http) {
    this.authenticator = authenticator;
    this.reviewAlertUseCase = reviewAlertUseCase;
    this.askAlertQuestionUseCase = askAlertQuestionUseCase;
    this.getAssessmentUseCase = getAssessmentUseCase;
    this.generateReportUseCase = generateReportUseCase;
    this.http = http;
  }

  public APIGatewayV2HTTPResponse dispatch(
      String method, String path, APIGatewayV2HTTPEvent event, String correlationId)
      throws IOException {
    if ("GET".equals(method)
        && ("/actuator/health/readiness".equals(path) || "/health".equals(path))) {
      return http.json(200, Map.of("status", "UP"), correlationId);
    }

    CallerIdentity caller =
        authenticator.verifyBearerHeader(
            HttpRequestSupport.headerIgnoreCase(event, "Authorization"));

    if ("GET".equals(method) && "/v1/alerts".equals(path)) {
      return listAlerts(caller, event, correlationId);
    }

    Matcher alertMatcher = ALERT_ID_PATH.matcher(path);
    if (alertMatcher.matches()) {
      UUID alertId = HttpRequestSupport.parseUuid(alertMatcher.group(1), "alertId");
      if ("GET".equals(method)) {
        requireAnyRole(caller, "ANALYST", "ADMIN");
        AlertWithAssessment detail = reviewAlertUseCase.getAlert(alertId);
        return http.json(200, AlertDetailResponse.from(detail), correlationId);
      }
      if ("PATCH".equals(method)) {
        requireAnyRole(caller, "ANALYST");
        TransitionAlertRequest req = http.parseBody(event, TransitionAlertRequest.class);
        AlertStatus target = HttpRequestSupport.parseAlertStatus(req.status(), null);
        Alert updated =
            reviewAlertUseCase.transition(
                alertId, target, req.note(), req.expectedVersion(), caller.sub());
        return http.json(200, updated, correlationId);
      }
    }

    Matcher askMatcher = ALERT_ASK_PATH.matcher(path);
    if ("POST".equals(method) && askMatcher.matches() && askAlertQuestionUseCase != null) {
      requireAnyRole(caller, "ANALYST", "ADMIN");
      UUID alertId = HttpRequestSupport.parseUuid(askMatcher.group(1), "alertId");
      AskAlertRequest req = http.parseBody(event, AskAlertRequest.class);
      AnalystQaAnswer answer = askAlertQuestionUseCase.ask(alertId, req.question());
      return http.json(200, AskAlertResponse.from(alertId, answer), correlationId);
    }

    Matcher assessmentMatcher = ASSESSMENT_PATH.matcher(path);
    if ("GET".equals(method) && assessmentMatcher.matches()) {
      requireAnyRole(caller, "ANALYST", "ADMIN");
      UUID transferId = HttpRequestSupport.parseUuid(assessmentMatcher.group(1), "transferId");
      return http.json(200, getAssessmentUseCase.getByTransferId(transferId), correlationId);
    }

    if ("POST".equals(method) && "/v1/reports".equals(path)) {
      requireAnyRole(caller, "ANALYST", "ADMIN");
      GenerateReportRequest req = http.parseBody(event, GenerateReportRequest.class);
      LocalDate date = HttpRequestSupport.parseDate(req.date(), "date");
      DailyReport report = generateReportUseCase.generate(date);
      return http.json(201, report, correlationId);
    }

    Matcher reportMatcher = REPORT_ID_PATH.matcher(path);
    if ("GET".equals(method) && reportMatcher.matches()) {
      requireAnyRole(caller, "ANALYST", "ADMIN");
      String reportId = reportMatcher.group(1);
      HttpRequestSupport.parseDate(reportId, "reportId");
      PresignedReportUrl url = generateReportUseCase.getDownloadUrl(reportId);
      return http.json(200, url, correlationId);
    }

    throw DomainException.notFound("Route not found: " + method + " " + path);
  }

  private APIGatewayV2HTTPResponse listAlerts(
      CallerIdentity caller, APIGatewayV2HTTPEvent event, String correlationId) throws IOException {
    requireAnyRole(caller, "ANALYST", "ADMIN");
    Map<String, String> query =
        event.getQueryStringParameters() == null ? Map.of() : event.getQueryStringParameters();
    AlertStatus status = HttpRequestSupport.parseAlertStatus(query.get("status"), AlertStatus.OPEN);
    Optional<RiskLevel> level = HttpRequestSupport.parseOptionalLevel(query.get("level"));
    int limit = HttpRequestSupport.parseLimit(query.get("limit"), 20);
    AlertPage page = reviewAlertUseCase.listAlerts(status, level, query.get("cursor"), limit);
    return http.json(200, page, correlationId);
  }

  private static void requireAnyRole(CallerIdentity caller, String... roles) {
    if (!caller.hasAnyRole(roles)) {
      throw DomainException.forbidden("Insufficient permissions");
    }
  }
}
