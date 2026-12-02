package com.fincore.payments.shared.web;

import com.fincore.payments.shared.domain.DomainException;
import com.fincore.payments.shared.domain.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Maps domain, validation, and runtime exceptions to RFC 9457 Problem Details (FR-PLT-007). */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
  private final ProblemDetailsFactory factory;

  public GlobalExceptionHandler(ProblemDetailsFactory factory) {
    this.factory = factory;
  }

  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ProblemDetail> handleDomain(
      DomainException ex, HttpServletRequest request) {
    ErrorCode code = ex.errorCode();
    MDC.put("errorCode", code.name());
    log.info("Business/domain rejection code={} path={}", code.name(), request.getRequestURI());
    return toResponse(code, ex.getMessage(), request.getRequestURI(), null);
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ProblemDetail> handleBeanValidation(
      MethodArgumentNotValidException ex, HttpServletRequest request) {
    List<FieldViolation> violations =
        ex.getBindingResult().getFieldErrors().stream()
            .map(err -> new FieldViolation(err.getField(), err.getDefaultMessage()))
            .toList();
    MDC.put("errorCode", ErrorCode.VALIDATION_ERROR.name());
    return toResponse(
        ErrorCode.VALIDATION_ERROR,
        "One or more fields failed validation.",
        request.getRequestURI(),
        violations);
  }

  @ExceptionHandler(HandlerMethodValidationException.class)
  public ResponseEntity<ProblemDetail> handleMethodValidation(
      HandlerMethodValidationException ex, HttpServletRequest request) {
    List<FieldViolation> violations =
        ex.getParameterValidationResults().stream()
            .flatMap(
                res ->
                    res.getResolvableErrors().stream()
                        .map(
                            err ->
                                new FieldViolation(
                                    res.getMethodParameter().getParameterName(),
                                    err.getDefaultMessage())))
            .toList();
    MDC.put("errorCode", ErrorCode.VALIDATION_ERROR.name());
    return toResponse(
        ErrorCode.VALIDATION_ERROR,
        "One or more parameters failed validation.",
        request.getRequestURI(),
        violations);
  }

  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class
  })
  public ResponseEntity<ProblemDetail> handleUnreadable(Exception ex, HttpServletRequest request) {
    MDC.put("errorCode", ErrorCode.VALIDATION_ERROR.name());
    return toResponse(
        ErrorCode.VALIDATION_ERROR,
        "Malformed request body or parameter.",
        request.getRequestURI(),
        null);
  }

  @ExceptionHandler(MissingRequestHeaderException.class)
  public ResponseEntity<ProblemDetail> handleMissingHeader(
      MissingRequestHeaderException ex, HttpServletRequest request) {
    if ("Idempotency-Key".equalsIgnoreCase(ex.getHeaderName())) {
      MDC.put("errorCode", ErrorCode.IDEMPOTENCY_KEY_MISSING.name());
      return toResponse(
          ErrorCode.IDEMPOTENCY_KEY_MISSING,
          "Idempotency-Key header is required.",
          request.getRequestURI(),
          null);
    }
    MDC.put("errorCode", ErrorCode.VALIDATION_ERROR.name());
    return toResponse(
        ErrorCode.VALIDATION_ERROR,
        "Required header missing: " + ex.getHeaderName(),
        request.getRequestURI(),
        null);
  }

  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ProblemDetail> handleAccessDenied(
      AccessDeniedException ex, HttpServletRequest request) {
    MDC.put("errorCode", ErrorCode.FORBIDDEN.name());
    return toResponse(
        ErrorCode.FORBIDDEN,
        "Caller lacks required role or ownership.",
        request.getRequestURI(),
        null);
  }

  @ExceptionHandler({
    DataAccessResourceFailureException.class,
    CannotGetJdbcConnectionException.class
  })
  public ResponseEntity<ProblemDetail> handleDbUnavailable(
      Exception ex, HttpServletRequest request) {
    MDC.put("errorCode", ErrorCode.SERVICE_UNAVAILABLE.name());
    log.error("Database unavailable on path={}", request.getRequestURI(), ex);
    return toResponse(
        ErrorCode.SERVICE_UNAVAILABLE,
        "Service temporarily unavailable.",
        request.getRequestURI(),
        null);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
    MDC.put("errorCode", ErrorCode.INTERNAL_ERROR.name());
    log.error("Unhandled exception on path={}", request.getRequestURI(), ex);
    return toResponse(
        ErrorCode.INTERNAL_ERROR, "An unexpected error occurred.", request.getRequestURI(), null);
  }

  private ResponseEntity<ProblemDetail> toResponse(
      ErrorCode code, String detail, String path, List<FieldViolation> errors) {
    ProblemDetail pd = factory.create(code, detail, path, errors);
    return ResponseEntity.status(code.httpStatus())
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(pd);
  }
}
