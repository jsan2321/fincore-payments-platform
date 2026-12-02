package com.fincore.payments.shared.domain;

public class LimitExceededException extends DomainException {
  public LimitExceededException(String detail) {
    super(ErrorCode.LIMIT_EXCEEDED, detail);
  }
}
