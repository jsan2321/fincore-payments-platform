package com.fincore.payments.shared.domain;

import java.util.Locale;

/** Canonical FinCore error codes from SRS Appendix A. */
public enum ErrorCode {
  VALIDATION_ERROR(400, "Validation error"),
  IDEMPOTENCY_KEY_MISSING(400, "Idempotency key missing"),
  UNAUTHENTICATED(401, "Unauthenticated"),
  FORBIDDEN(403, "Forbidden"),
  ACCOUNT_NOT_FOUND(404, "Account not found"),
  TRANSFER_NOT_FOUND(404, "Transfer not found"),
  NOT_FOUND(404, "Not found"),
  IDEMPOTENCY_KEY_REUSED(409, "Idempotency key reused"),
  IDEMPOTENCY_IN_PROGRESS(409, "Idempotency in progress"),
  INVALID_STATE_TRANSITION(409, "Invalid state transition"),
  INSUFFICIENT_FUNDS(422, "Insufficient funds"),
  ACCOUNT_NOT_ACTIVE(422, "Account not active"),
  SAME_ACCOUNT(422, "Same account"),
  CURRENCY_NOT_SUPPORTED(422, "Currency not supported"),
  LIMIT_EXCEEDED(422, "Limit exceeded"),
  INTERNAL_ERROR(500, "Internal error"),
  SERVICE_UNAVAILABLE(503, "Service unavailable");

  private static final String PROBLEM_BASE = "https://fincore.example/problems/";

  private final int httpStatus;
  private final String title;

  ErrorCode(int httpStatus, String title) {
    this.httpStatus = httpStatus;
    this.title = title;
  }

  public int httpStatus() {
    return httpStatus;
  }

  public String title() {
    return title;
  }

  public String problemTypeUri() {
    return PROBLEM_BASE + name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
