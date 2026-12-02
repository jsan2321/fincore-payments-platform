package com.fincore.payments.shared.domain;

public class IdempotencyKeyReusedException extends DomainException {
  public IdempotencyKeyReusedException(String detail) {
    super(ErrorCode.IDEMPOTENCY_KEY_REUSED, detail);
  }
}
