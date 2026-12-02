package com.fincore.risk.api.web;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.domain.shared.DomainException;
import com.fincore.risk.domain.shared.ErrorCode;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Builds RFC 9457 {@code application/problem+json} HTTP responses. */
public final class ProblemDetailsMapper {

  private final ObjectMapper objectMapper;

  public ProblemDetailsMapper(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public APIGatewayV2HTTPResponse fromDomainException(
      DomainException ex, String path, String correlationId) {
    ErrorCode code = ex.errorCode();
    return build(code.httpStatus(), code.name(), ex.getMessage(), path, correlationId);
  }

  public APIGatewayV2HTTPResponse internalError(String path, String correlationId) {
    return build(
        500, "INTERNAL_ERROR", "An unexpected internal error occurred", path, correlationId);
  }

  public APIGatewayV2HTTPResponse serviceUnavailable(String path, String correlationId) {
    return build(
        503,
        "SERVICE_UNAVAILABLE",
        "Upstream storage or dependency is temporarily unavailable",
        path,
        correlationId);
  }

  private APIGatewayV2HTTPResponse build(
      int status, String code, String detail, String path, String correlationId) {
    String slug = code.toLowerCase(Locale.ROOT).replace('_', '-');
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "https://fincore.example/problems/" + slug);
    body.put("title", code.replace('_', ' '));
    body.put("status", status);
    body.put("detail", detail);
    body.put("instance", path);
    body.put("code", code);
    body.put("correlationId", correlationId);
    try {
      return APIGatewayV2HTTPResponse.builder()
          .withStatusCode(status)
          .withHeaders(
              Map.of("Content-Type", "application/problem+json", "X-Correlation-Id", correlationId))
          .withBody(objectMapper.writeValueAsString(body))
          .build();
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to serialize problem details", ex);
    }
  }
}
