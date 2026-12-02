package com.fincore.risk.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.api.security.CallerIdentity;
import com.fincore.risk.application.ReviewAlertUseCase;
import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertExplanation;
import com.fincore.risk.domain.alerts.AlertPage;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.alerts.AlertStatusHistoryEntry;
import com.fincore.risk.domain.ports.AlertRepository;
import com.fincore.risk.domain.scoring.RiskLevel;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkClientException;

/** Verifies RFC 9457 503 SERVICE_UNAVAILABLE mapping on upstream AWS SDK failures. */
class AlertsApiHandlerExceptionTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  void sdkExceptionReturns503ServiceUnavailableProblemDetails() throws Exception {
    AlertRepository failingRepo =
        new AlertRepository() {
          @Override
          public Optional<Alert> findById(UUID alertId) {
            throw SdkClientException.create("DynamoDB unreachable");
          }

          @Override
          public AlertPage listByStatus(
              AlertStatus status, Optional<RiskLevel> levelFilter, String cursor, int limit) {
            throw SdkClientException.create("DynamoDB unreachable");
          }

          @Override
          public void attachExplanation(
              UUID alertId, AlertExplanation explanation, Instant updatedAt) {}

          @Override
          public Alert transitionStatus(
              UUID alertId,
              AlertStatus expectedCurrentStatus,
              AlertStatus newStatus,
              long expectedVersion,
              AlertStatusHistoryEntry historyEntry) {
            throw new UnsupportedOperationException();
          }

          @Override
          public List<Alert> findByDate(LocalDate dateUtc) {
            return List.of();
          }
        };

    AlertsApiHandler handler =
        new AlertsApiHandler(
            hdr -> new CallerIdentity("analyst-1", Set.of("ANALYST")),
            new ReviewAlertUseCase(failingRepo, null, Clock.systemUTC()),
            null,
            null,
            MAPPER);

    APIGatewayV2HTTPEvent event =
        APIGatewayV2HTTPEvent.builder()
            .withRawPath("/v1/alerts")
            .withHeaders(Map.of("Authorization", "Bearer test", "X-Correlation-Id", "corr-503"))
            .withRequestContext(
                APIGatewayV2HTTPEvent.RequestContext.builder()
                    .withHttp(
                        APIGatewayV2HTTPEvent.RequestContext.Http.builder()
                            .withMethod("GET")
                            .withPath("/v1/alerts")
                            .build())
                    .build())
            .build();

    APIGatewayV2HTTPResponse resp = handler.handleRequest(event, null);
    assertThat(resp.getStatusCode()).isEqualTo(503);
    JsonNode json = MAPPER.readTree(resp.getBody());
    assertThat(json.get("code").asText()).isEqualTo("SERVICE_UNAVAILABLE");
    assertThat(json.get("correlationId").asText()).isEqualTo("corr-503");
  }
}
