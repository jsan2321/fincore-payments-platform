package com.fincore.risk.api.web;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.shared.DomainException;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** HTTP request parsing and JSON response serialization helpers for {@link AlertsRouter}. */
public final class HttpRequestSupport {

  private final ObjectMapper objectMapper;

  public HttpRequestSupport(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public APIGatewayV2HTTPResponse json(int status, Object body, String correlationId)
      throws IOException {
    return APIGatewayV2HTTPResponse.builder()
        .withStatusCode(status)
        .withHeaders(Map.of("Content-Type", "application/json", "X-Correlation-Id", correlationId))
        .withBody(objectMapper.writeValueAsString(body))
        .build();
  }

  public <T> T parseBody(APIGatewayV2HTTPEvent event, Class<T> type) {
    String raw = event.getBody();
    if (event.getIsBase64Encoded() && raw != null) {
      raw = new String(Base64.getDecoder().decode(raw));
    }
    if (raw == null || raw.isBlank()) {
      throw DomainException.validation("Request body is required");
    }
    try {
      return objectMapper.readValue(raw, type);
    } catch (IOException ex) {
      throw DomainException.validation("Malformed JSON request body");
    }
  }

  public static UUID parseUuid(String raw, String field) {
    try {
      return UUID.fromString(raw);
    } catch (IllegalArgumentException ex) {
      throw DomainException.validation("Invalid UUID for " + field);
    }
  }

  public static LocalDate parseDate(String raw, String field) {
    if (raw == null || raw.isBlank()) {
      throw DomainException.validation(field + " is required (YYYY-MM-DD)");
    }
    try {
      return LocalDate.parse(raw);
    } catch (DateTimeParseException ex) {
      throw DomainException.validation("Invalid ISO date for " + field + " (expected YYYY-MM-DD)");
    }
  }

  public static AlertStatus parseAlertStatus(String raw, AlertStatus defaultIfNull) {
    if (raw == null || raw.isBlank()) {
      return defaultIfNull;
    }
    try {
      return AlertStatus.valueOf(raw.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      throw DomainException.validation("Invalid status: " + raw);
    }
  }

  public static Optional<RiskLevel> parseOptionalLevel(String raw) {
    if (raw == null || raw.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(RiskLevel.valueOf(raw.trim().toUpperCase()));
    } catch (IllegalArgumentException ex) {
      throw DomainException.validation("Invalid level: " + raw);
    }
  }

  public static int parseLimit(String raw, int defaultLimit) {
    if (raw == null || raw.isBlank()) {
      return defaultLimit;
    }
    try {
      int limit = Integer.parseInt(raw);
      if (limit < 1 || limit > 100) {
        throw DomainException.validation("limit must be between 1 and 100");
      }
      return limit;
    } catch (NumberFormatException ex) {
      throw DomainException.validation("Invalid integer limit: " + raw);
    }
  }

  public static String resolvePath(APIGatewayV2HTTPEvent event) {
    if (event != null && event.getRawPath() != null) {
      return event.getRawPath();
    }
    if (event != null
        && event.getRequestContext() != null
        && event.getRequestContext().getHttp() != null
        && event.getRequestContext().getHttp().getPath() != null) {
      return event.getRequestContext().getHttp().getPath();
    }
    return "/";
  }

  public static String resolveMethod(APIGatewayV2HTTPEvent event) {
    if (event != null
        && event.getRequestContext() != null
        && event.getRequestContext().getHttp() != null
        && event.getRequestContext().getHttp().getMethod() != null) {
      return event.getRequestContext().getHttp().getMethod().toUpperCase();
    }
    return "GET";
  }

  public static String resolveCorrelationId(APIGatewayV2HTTPEvent event) {
    String hdr = headerIgnoreCase(event, "X-Correlation-Id");
    return (hdr == null || hdr.isBlank()) ? UUID.randomUUID().toString() : hdr.trim();
  }

  public static String headerIgnoreCase(APIGatewayV2HTTPEvent event, String name) {
    if (event == null || event.getHeaders() == null) {
      return null;
    }
    for (Map.Entry<String, String> entry : event.getHeaders().entrySet()) {
      if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
        return entry.getValue();
      }
    }
    return null;
  }
}
