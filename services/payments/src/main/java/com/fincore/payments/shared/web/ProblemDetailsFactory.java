package com.fincore.payments.shared.web;

import com.fincore.payments.shared.domain.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Builds RFC 9457 {@code application/problem+json} responses with code and correlationId. */
@Component
public class ProblemDetailsFactory {

  private final ObjectMapper objectMapper;

  public ProblemDetailsFactory(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public ProblemDetail create(
      ErrorCode code, String detail, String instancePath, List<FieldViolation> errors) {
    ProblemDetail pd = ProblemDetail.forStatus(code.httpStatus());
    pd.setType(URI.create(code.problemTypeUri()));
    pd.setTitle(code.title());
    if (detail != null && !detail.isBlank()) {
      pd.setDetail(detail);
    }
    if (instancePath != null && !instancePath.isBlank()) {
      pd.setInstance(URI.create(instancePath));
    }
    pd.setProperty("code", code.name());
    pd.setProperty("correlationId", MDC.get(CorrelationIdFilter.MDC_KEY));
    if (errors != null && !errors.isEmpty()) {
      pd.setProperty("errors", errors);
    }
    return pd;
  }

  public void writeToResponse(
      HttpServletResponse response, ErrorCode code, String detail, String instancePath)
      throws IOException {
    ProblemDetail pd = create(code, detail, instancePath, null);
    response.setStatus(code.httpStatus());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    objectMapper.writeValue(response.getWriter(), pd);
  }
}
