package com.fincore.payments.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Accepts or generates {@code X-Correlation-Id}, binds it to MDC, and echoes it (FR-PLT-004). */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

  public static final String HEADER_NAME = "X-Correlation-Id";
  public static final String MDC_KEY = "correlationId";
  private static final Pattern VALID_CORRELATION = Pattern.compile("^[\\x21-\\x7E]{1,64}$");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String incoming = request.getHeader(HEADER_NAME);
    String correlationId =
        (incoming != null && VALID_CORRELATION.matcher(incoming).matches())
            ? incoming
            : UUID.randomUUID().toString();

    MDC.put(MDC_KEY, correlationId);
    MDC.put("httpMethod", request.getMethod());
    MDC.put("httpPath", request.getRequestURI());
    response.setHeader(HEADER_NAME, correlationId);
    try {
      filterChain.doFilter(request, response);
    } finally {
      MDC.clear();
    }
  }
}
