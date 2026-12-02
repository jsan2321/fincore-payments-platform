package com.fincore.risk.domain.shared;

/** Typed domain exception for Risk & Alerts with factory helpers per failure mode. */
public final class DomainException extends RuntimeException {

  private final ErrorCode errorCode;

  private DomainException(ErrorCode errorCode, String message) {
    super(message);
    this.errorCode = errorCode;
  }

  private DomainException(ErrorCode errorCode, String message, Throwable cause) {
    super(message, cause);
    this.errorCode = errorCode;
  }

  public ErrorCode errorCode() {
    return errorCode;
  }

  public static DomainException validation(String message) {
    return new DomainException(ErrorCode.VALIDATION_ERROR, message);
  }

  public static DomainException unauthenticated(String message) {
    return new DomainException(ErrorCode.UNAUTHENTICATED, message);
  }

  public static DomainException forbidden(String message) {
    return new DomainException(ErrorCode.FORBIDDEN, message);
  }

  public static DomainException alertNotFound(String message) {
    return new DomainException(ErrorCode.ALERT_NOT_FOUND, message);
  }

  public static DomainException notFound(String message) {
    return new DomainException(ErrorCode.NOT_FOUND, message);
  }

  public static DomainException invalidTransition(String message) {
    return new DomainException(ErrorCode.INVALID_STATE_TRANSITION, message);
  }

  public static DomainException versionConflict(String message) {
    return new DomainException(ErrorCode.VERSION_CONFLICT, message);
  }

  public static DomainException unavailable(String message, Throwable cause) {
    return new DomainException(ErrorCode.SERVICE_UNAVAILABLE, message, cause);
  }
}
