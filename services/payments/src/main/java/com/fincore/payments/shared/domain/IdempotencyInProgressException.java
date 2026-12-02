package com.fincore.payments.shared.domain;

public class IdempotencyInProgressException extends DomainException {
  public IdempotencyInProgressException(String detail) {
    super(ErrorCode.IDEMPOTENCY_IN_PROGRESS, detail);
  }
}
