package com.fincore.payments.shared.domain;

/** Base framework-free exception mapped to RFC 9457 Problem Details at the web boundary. */
public abstract class DomainException extends RuntimeException {

  private final ErrorCode errorCode;

  protected DomainException(ErrorCode errorCode, String detail) {
    super(detail);
    this.errorCode = errorCode;
  }

  public ErrorCode errorCode() {
    return errorCode;
  }
}
