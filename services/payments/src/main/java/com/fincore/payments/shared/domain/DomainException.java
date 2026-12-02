package com.fincore.payments.shared.domain;

/** Framework-free domain exception mapped to RFC 9457 Problem Details at the web boundary. */
public class DomainException extends RuntimeException {

  private final ErrorCode errorCode;

  public DomainException(ErrorCode errorCode, String detail) {
    super(detail);
    this.errorCode = errorCode;
  }

  public ErrorCode errorCode() {
    return errorCode;
  }

  public static DomainException of(ErrorCode errorCode, String detail) {
    return new DomainException(errorCode, detail);
  }

  public static DomainException validation(String detail) {
    return new DomainException(ErrorCode.VALIDATION_ERROR, detail);
  }

  public static DomainException currencyNotSupported(String detail) {
    return new DomainException(ErrorCode.CURRENCY_NOT_SUPPORTED, detail);
  }

  public static DomainException forbidden(String detail) {
    return new DomainException(ErrorCode.FORBIDDEN, detail);
  }

  public static DomainException accountNotFound(String detail) {
    return new DomainException(ErrorCode.ACCOUNT_NOT_FOUND, detail);
  }

  public static DomainException transferNotFound(String detail) {
    return new DomainException(ErrorCode.TRANSFER_NOT_FOUND, detail);
  }

  public static DomainException insufficientFunds(String detail) {
    return new DomainException(ErrorCode.INSUFFICIENT_FUNDS, detail);
  }

  public static DomainException accountNotActive(String detail) {
    return new DomainException(ErrorCode.ACCOUNT_NOT_ACTIVE, detail);
  }

  public static DomainException sameAccount(String detail) {
    return new DomainException(ErrorCode.SAME_ACCOUNT, detail);
  }

  public static DomainException limitExceeded(String detail) {
    return new DomainException(ErrorCode.LIMIT_EXCEEDED, detail);
  }

  public static DomainException invalidStateTransition(String detail) {
    return new DomainException(ErrorCode.INVALID_STATE_TRANSITION, detail);
  }

  public static DomainException idempotencyKeyMissing(String detail) {
    return new DomainException(ErrorCode.IDEMPOTENCY_KEY_MISSING, detail);
  }

  public static DomainException idempotencyKeyReused(String detail) {
    return new DomainException(ErrorCode.IDEMPOTENCY_KEY_REUSED, detail);
  }

  public static DomainException idempotencyInProgress(String detail) {
    return new DomainException(ErrorCode.IDEMPOTENCY_IN_PROGRESS, detail);
  }
}
