package com.fincore.payments.shared.security;

import com.fincore.payments.shared.domain.ErrorCode;
import com.fincore.payments.shared.web.ProblemDetailsFactory;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Verifies {@code X-Origin-Verify} injected by API Gateway when enabled on AWS (SRS §5.4).
 *
 * <p>No-op locally when {@code fincore.security.origin-verify-secret} is blank. Health checks
 * remain reachable for ALB target group probes.
 */
public class OriginVerifyFilter extends OncePerRequestFilter {

  public static final String HEADER_NAME = "X-Origin-Verify";

  private final byte[] expectedSecret;
  private final ProblemDetailsFactory problemDetailsFactory;

  public OriginVerifyFilter(String expectedSecret, ProblemDetailsFactory problemDetailsFactory) {
    this.expectedSecret =
        (expectedSecret == null || expectedSecret.isBlank())
            ? null
            : expectedSecret.getBytes(StandardCharsets.UTF_8);
    this.problemDetailsFactory = problemDetailsFactory;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    if (expectedSecret == null) {
      return true;
    }
    String path = request.getRequestURI();
    return path.startsWith("/actuator/health");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String header = request.getHeader(HEADER_NAME);
    byte[] provided = header == null ? new byte[0] : header.getBytes(StandardCharsets.UTF_8);
    if (!MessageDigest.isEqual(expectedSecret, provided)) {
      problemDetailsFactory.writeToResponse(
          response,
          ErrorCode.FORBIDDEN,
          "Direct origin access is forbidden.",
          request.getRequestURI());
      return;
    }
    filterChain.doFilter(request, response);
  }
}
