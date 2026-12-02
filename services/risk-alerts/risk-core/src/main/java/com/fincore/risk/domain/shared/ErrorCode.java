package com.fincore.risk.domain.shared;

/** Standardized domain error codes mapped to RFC 9457 HTTP statuses in alerts-api. */
public enum ErrorCode {
  VALIDATION_ERROR(400),
  UNAUTHENTICATED(401),
  FORBIDDEN(403),
  ALERT_NOT_FOUND(404),
  NOT_FOUND(404),
  INVALID_STATE_TRANSITION(409),
  VERSION_CONFLICT(409),
  SERVICE_UNAVAILABLE(503);

  private final int httpStatus;

  ErrorCode(int httpStatus) {
    this.httpStatus = httpStatus;
  }

  public int httpStatus() {
    return httpStatus;
  }
}
